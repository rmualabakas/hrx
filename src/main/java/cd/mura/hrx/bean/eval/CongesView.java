package cd.mura.hrx.bean.eval;

import cd.mura.hrx.bean.config.LoginBean;
import cd.mura.hrx.entity.config.Conge;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.service.AlertesService;
import cd.mura.hrx.service.AlertesService.Attendu;
import cd.mura.hrx.service.CongeService;
import cd.mura.hrx.service.EquipeService;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.ejb.EJBException;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Page « Congés et intérims » : chacun déclare ses absences et désigne son intérim ; le N+1 gère celles de son équipe,
 * la DCHT celles de tous. L'intérimaire y retrouve les actions qui attendent la personne qu'il remplace.
 */
@Named
@ViewScoped
public class CongesView implements Serializable {

    private static final java.time.format.DateTimeFormatter JJ = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @Inject private LoginBean loginBean;
    @EJB private CongeService service;
    @EJB private EquipeService equipeService;
    @EJB private AlertesService alertes;
    @EJB private cd.mura.hrx.dao.config.UserDAO userDAO;

    @Getter private List<Conge> mesConges = List.of(), congesEquipe = List.of(), congesTous = List.of(), interims = List.of(), interimsAVenir = List.of();
    @Getter private boolean dcht, aUneEquipe;
    /** Actions en attente, par congé dont j'assure l'intérim. */
    @Getter private Map<Integer, List<Attendu>> actionsInterim = new HashMap<>();
    /** De retour d'absence : fiches sur lesquelles mon intérim a agi, à revoir. */
    @Getter private List<cd.mura.hrx.entity.eval.Evaluation> fichesARevoir = List.of();

    // formulaire
    @Getter @Setter private Integer editId;
    @Getter @Setter private Users salarie;
    @Getter @Setter private Users interim;
    @Getter @Setter private Date debut, fin;
    @Getter @Setter private String motif, commentaire;
    @Getter private boolean pourMoi = true;

    @PostConstruct
    public void init() { recharger(); }

    private Users moi() { return loginBean.getUsers(); }

    public void recharger() {
        Users me = moi();
        if (me == null) return;
        dcht = service.estDcht(me);
        mesConges = service.congesDe(me.getId());
        congesEquipe = service.congesEquipe(me.getId());
        aUneEquipe = !congesEquipe.isEmpty() || hasEquipe(me);
        congesTous = dcht ? service.congesRecents() : List.of();
        interims = service.interimsEnCours(me.getId());
        interimsAVenir = service.interimsAVenir(me.getId());
        fichesARevoir = service.traiteesParInterim(me.getId());
        actionsInterim = new HashMap<>();
        if (!interims.isEmpty()) {
            Map<Integer, Conge> parAbsent = new HashMap<>();
            for (Conge c : interims) parAbsent.put(c.getSalarie().getId(), c);
            List<Attendu> tout;
            try { tout = alertes.attendus(true); } catch (Exception ex) { tout = List.of(); }
            for (Attendu a : tout) {
                Conge c = parAbsent.get(a.destinataireId());
                if (c != null) actionsInterim.computeIfAbsent(c.getId(), k -> new ArrayList<>()).add(a);
            }
            actionsInterim.values().forEach(l -> l.sort(Comparator.comparing(Attendu::echeance, Comparator.nullsLast(Comparator.naturalOrder()))));
        }
    }

    private boolean hasEquipe(Users me) {
        try { return !userDAO.findBySuperieur(me.getId()).isEmpty(); } catch (Exception e) { return false; }
    }

    public List<Attendu> actions(Conge c) { return actionsInterim.getOrDefault(c.getId(), List.of()); }

    public String[] getMotifs() { return Conge.MOTIFS; }

    /** RH (DCHT) : congés en cours ou à venir sans intérim désigné, pour en désigner un à la place de la personne. */
    public List<Conge> getSansInterim() {
        return congesTous.stream().filter(c -> c.getInterim() == null && !c.isAnnule() && !c.isTermine()).toList();
    }

    /** Jours ouvrés du congé (week-ends et jours fériés exclus). */
    public int joursOuvres(Conge c) { return service.joursOuvres(c); }

    // ------------------------------------------------------------------ formulaire

    public void nouveau(boolean pourMoi) {
        this.pourMoi = pourMoi;
        editId = null; salarie = pourMoi ? moi() : null; interim = null; debut = null; fin = null; motif = Conge.MOTIFS[0]; commentaire = null;
    }

    /** Ouvre le formulaire d'un congé existant, prêt à désigner (ou changer) l'intérim. */
    public void designerInterim(Conge c) { modifier(c); }

    public void modifier(Conge c) {
        pourMoi = c.getSalarie().getId() == moi().getId();
        editId = c.getId(); salarie = c.getSalarie(); interim = c.getInterim();
        debut = date(c.getDebut()); fin = date(c.getFin()); motif = c.getMotif(); commentaire = c.getCommentaire();
    }

    public void enregistrer() {
        try {
            Conge c = new Conge();
            if (editId != null) c.setId(editId);
            c.setSalarie(pourMoi ? moi() : salarie);
            if (c.getSalarie() == null) throw new IllegalArgumentException("Choisissez le collaborateur concerné");
            c.setInterim(interim); c.setDebut(local(debut)); c.setFin(local(fin)); c.setMotif(motif); c.setCommentaire(commentaire);
            Conge ok = service.enregistrer(c, moi());
            info(editId == null ? "Absence enregistrée" : "Absence modifiée",
                    ok.getSalarie().getNomComplet() + " du " + ok.getDebut().format(JJ) + " au " + ok.getFin().format(JJ) + " (" + service.joursOuvres(ok) + " jour(s) ouvré(s))" + (ok.getInterim() == null ? " : sans intérim, les actions iront au supérieur hiérarchique." : " : intérim assuré par " + ok.getInterim().getNomComplet() + "."));
            org.primefaces.PrimeFaces.current().executeScript("PF('dlgConge').hide()");
            recharger();
        } catch (EJBException ex) {
            erreur(ex.getCausedByException() != null ? ex.getCausedByException() : ex);
        } catch (RuntimeException ex) { erreur(ex); }
    }

    public void annuler(Conge c) {
        try {
            boolean enCours = c.isEnCours();
            service.annuler(c.getId(), moi());
            info(enCours ? "Retour anticipé enregistré" : "Absence annulée", c.getSalarie().getNomComplet());
            recharger();
        } catch (EJBException ex) {
            erreur(ex.getCausedByException() != null ? ex.getCausedByException() : ex);
        } catch (RuntimeException ex) { erreur(ex); }
    }

    public boolean peutGerer(Conge c) { return !c.isAnnule() && !c.isTermine() && service.peutGerer(moi(), c.getSalarie()); }

    public List<Users> completer(String q) { return equipeService.rechercher(q, moi().getId()); }

    /** Collaborateur pour qui on déclare : N+1 → ses collaborateurs directs ; DCHT → tout le monde. */
    public List<Users> completerSalarie(String q) {
        List<Users> l = equipeService.rechercher(q, moi().getId());
        if (dcht) return l;
        return l.stream().filter(u -> service.peutGerer(moi(), u)).toList();
    }

    private static Date date(LocalDate d) { return d == null ? null : Date.from(d.atStartOfDay(ZoneId.systemDefault()).toInstant()); }
    private static LocalDate local(Date d) { return d == null ? null : d.toInstant().atZone(ZoneId.systemDefault()).toLocalDate(); }

    private static void info(String t, String d) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_INFO, t, d)); }
    private static void erreur(Throwable ex) {
        Throwable c = ex; while (c.getCause() != null && c.getMessage() == null) c = c.getCause();
        FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, "Enregistrement impossible", c.getMessage()));
        FacesContext.getCurrentInstance().validationFailed();
    }
}
