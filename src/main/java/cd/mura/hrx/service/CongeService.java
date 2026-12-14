package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Conge;
import cd.mura.hrx.entity.config.NotificationDifferee;
import cd.mura.hrx.entity.config.Users;
import jakarta.ejb.EJB;
import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.time.LocalDate;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Congés et intérims. Un congé est déclaré par la personne, son N+1 direct ou la DCHT. Pendant le congé :
 * <ul>
 *   <li>l'intérim désigné agit à la place de l'absent sur les fiches où il est attendu comme responsable ;</li>
 *   <li>les e-mails « à traiter » délégables sont redirigés vers l'intérim (ou, à défaut, le supérieur) ; les autres
 *       sont mis de côté et repris dans un récapitulatif envoyé au retour ;</li>
 *   <li>les relances de l'absent sont gelées et ses échéances décalées du nombre de jours de congé.</li>
 * </ul>
 * Les droits sont contrôlés ici, côté serveur, quel que soit l'écran appelant.
 */
@Stateless
public class CongeService {

    private static final Logger LOG = Logger.getLogger(CongeService.class.getName());
    private static final int ROOT_PROFIL_ID = 1;
    /** Fenêtre avant l'échéance dans laquelle un congé la décale. */
    public static final int FENETRE_DECALAGE_JOURS = 30;

    @PersistenceContext(unitName = "PU") private EntityManager em;
    @EJB private cd.mura.hrx.dao.config.PrivilegeDAO privilegeDAO;
    @EJB private NotificationService notifications;
    @EJB private CalendrierService calendrier;
    @jakarta.inject.Inject private AuditService auditService;

    // ------------------------------------------------------------------ lecture

    /** Congé en cours de la personne ce jour-là, ou null. */
    public Conge congeLe(int userId, LocalDate jour) {
        List<Conge> l = em.createQuery("select c from Conge c where c.salarie.id = :u and c.annule = false and c.debut <= :j and c.fin >= :j order by c.debut", Conge.class)
                .setParameter("u", userId).setParameter("j", jour).setMaxResults(1).getResultList();
        return l.isEmpty() ? null : l.get(0);
    }
    public Conge congeEnCours(int userId) { return congeLe(userId, LocalDate.now()); }
    public boolean estEnConge(int userId) { return congeEnCours(userId) != null; }

    /** Vrai si {@code acteurId} assure aujourd'hui l'intérim de {@code titulaireId}. */
    public boolean remplace(int acteurId, Integer titulaireId) {
        if (titulaireId == null || titulaireId <= 0 || acteurId == titulaireId) return false;
        Conge c = congeEnCours(titulaireId);
        return c != null && c.getInterim() != null && c.getInterim().getId() == acteurId;
    }
    public boolean remplace(Users acteur, Users titulaire) { return acteur != null && titulaire != null && remplace(acteur.getId(), titulaire.getId()); }

    /**
     * Vrai si {@code interimId} assurait l'intérim de {@code titulaireId} au moment {@code quand} : l'action faite alors par
     * l'intérim peut être révisée par le titulaire à son retour.
     */
    public boolean aRemplace(Integer interimId, int titulaireId, Date quand) {
        if (interimId == null || quand == null || interimId == titulaireId) return false;
        LocalDate j = quand.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        return em.createQuery("select count(c) from Conge c where c.salarie.id = :t and c.interim.id = :i and c.annule = false and c.debut <= :j and c.fin >= :j", Long.class)
                .setParameter("t", titulaireId).setParameter("i", interimId).setParameter("j", j).getSingleResult() > 0;
    }

    /**
     * Évaluations non encore validées sur lesquelles un intérim de la personne a agi pendant une de ses absences des 90 derniers
     * jours (évaluation à la place du N+1, avis du directeur, visa du N+2) : à revoir au retour.
     */
    public List<cd.mura.hrx.entity.eval.Evaluation> traiteesParInterim(int titulaireId) {
        List<cd.mura.hrx.entity.eval.Evaluation> l = new ArrayList<>();
        Set<Integer> vus = new HashSet<>();
        for (Conge c : em.createQuery("select c from Conge c where c.salarie.id = :t and c.annule = false and c.interim is not null and c.fin >= :d and c.debut <= :j", Conge.class)
                .setParameter("t", titulaireId).setParameter("d", LocalDate.now().minusDays(90)).setParameter("j", LocalDate.now()).getResultList()) {
            Date de = java.sql.Timestamp.valueOf(c.getDebut().atStartOfDay()), a = java.sql.Timestamp.valueOf(c.getFin().plusDays(1).atStartOfDay());
            for (cd.mura.hrx.entity.eval.Evaluation e : em.createQuery("""
                    select e from Evaluation e join fetch e.salarie where e.statut <> 'VALIDEE' and (
                       (e.evaluePar.id = :i and e.evaluateur.id = :t and e.dateEvaluation >= :de and e.dateEvaluation < :a)
                    or (e.directeur.id = :i and e.dateAvisDirecteur >= :de and e.dateAvisDirecteur < :a)
                    or (e.n2.id = :i and e.dateVisaN2 >= :de and e.dateVisaN2 < :a))""", cd.mura.hrx.entity.eval.Evaluation.class)
                    .setParameter("i", c.getInterim().getId()).setParameter("t", titulaireId).setParameter("de", de).setParameter("a", a).getResultList())
                if (vus.add(e.getId())) l.add(e);
        }
        return l;
    }

    /** Élément traité par l'intérim pendant une absence, que le titulaire peut revoir à son retour. */
    public static final class ARevoir implements java.io.Serializable {
        private final String libelle, lien, etat;
        public ARevoir(String libelle, String lien, String etat) { this.libelle = libelle; this.lien = lien; this.etat = etat; }
        public String getLibelle() { return libelle; }
        public String getLien() { return lien; }
        public String getEtat() { return etat; }
    }

    /**
     * Tout ce que l'intérim a fait à la place du titulaire pendant ses absences des 90 derniers jours et qui reste révisable :
     * évaluations annuelles et de fin d'essai non validées, fiches d'objectifs signées par l'intérim.
     */
    public List<ARevoir> aRevoir(int titulaireId) {
        List<ARevoir> l = new ArrayList<>();
        for (cd.mura.hrx.entity.eval.Evaluation e : traiteesParInterim(titulaireId))
            l.add(new ARevoir("Évaluation de " + e.getSalarie().getNomComplet(), "/ui/fiche?id=" + e.getId(), e.getStatutLabel()));
        Set<Integer> essais = new HashSet<>(), fiches = new HashSet<>();
        for (Conge c : congesInterimRecents(titulaireId)) {
            Date de = java.sql.Timestamp.valueOf(c.getDebut().atStartOfDay()), a = java.sql.Timestamp.valueOf(c.getFin().plusDays(1).atStartOfDay());
            int i = c.getInterim().getId();
            for (cd.mura.hrx.entity.eval.EvaluationEssai e : em.createQuery("""
                    select e from EvaluationEssai e join fetch e.salarie where e.statut = 'TRANSMISE' and (
                       (e.transmisPar.id = :i and e.evaluateur.id = :t and e.dateTransmission >= :de and e.dateTransmission < :a)
                    or (e.directeur.id = :i and e.dateAvisDirecteur >= :de and e.dateAvisDirecteur < :a)
                    or (e.n2.id = :i and e.dateVisaN2 >= :de and e.dateVisaN2 < :a))""", cd.mura.hrx.entity.eval.EvaluationEssai.class)
                    .setParameter("i", i).setParameter("t", titulaireId).setParameter("de", de).setParameter("a", a).getResultList())
                if (essais.add(e.getId()))
                    l.add(new ARevoir("Évaluation (" + e.getTypeLabel() + ") de " + e.getSalarie().getNomComplet(), "/ui/periodeEssai?id=" + e.getId(), e.getStatutLabel()));
            for (cd.mura.hrx.entity.eval.FicheObjectifs f : em.createQuery("""
                    select f from FicheObjectifs f join fetch f.salarie where f.signataireN1.id = :i and f.salarie.superieurHierarchique.id = :t
                    and f.dateSignatureN1 >= :de and f.dateSignatureN1 < :a""", cd.mura.hrx.entity.eval.FicheObjectifs.class)
                    .setParameter("i", i).setParameter("t", titulaireId).setParameter("de", de).setParameter("a", a).getResultList())
                if (fiches.add(f.getId()))
                    l.add(new ARevoir("Objectifs " + f.getExercice() + " de " + f.getSalarie().getNomComplet(),
                            "/ui/objectifs?salarie=" + f.getSalarie().getId() + "&exercice=" + f.getExercice(), f.isSignee() ? "Signée par votre intérim" : "Validée par votre intérim"));
        }
        return l;
    }

    /** Absences des 90 derniers jours, commencées, avec un intérim désigné. */
    private List<Conge> congesInterimRecents(int titulaireId) {
        return em.createQuery("select c from Conge c where c.salarie.id = :t and c.annule = false and c.interim is not null and c.fin >= :d and c.debut <= :j", Conge.class)
                .setParameter("t", titulaireId).setParameter("d", LocalDate.now().minusDays(90)).setParameter("j", LocalDate.now()).getResultList();
    }

    /** Congés en cours dont la personne assure l'intérim. */
    public List<Conge> interimsEnCours(int acteurId) {
        LocalDate j = LocalDate.now();
        return em.createQuery("select c from Conge c where c.interim.id = :a and c.annule = false and c.debut <= :j and c.fin >= :j order by c.fin", Conge.class)
                .setParameter("a", acteurId).setParameter("j", j).getResultList();
    }

    /** Intérims à venir confiés à la personne. */
    public List<Conge> interimsAVenir(int acteurId) {
        return em.createQuery("select c from Conge c where c.interim.id = :a and c.annule = false and c.debut > :j order by c.debut", Conge.class)
                .setParameter("a", acteurId).setParameter("j", LocalDate.now()).getResultList();
    }

    public List<Conge> congesDe(int userId) {
        return em.createQuery("select c from Conge c where c.salarie.id = :u order by c.debut desc", Conge.class).setParameter("u", userId).setMaxResults(50).getResultList();
    }

    /** Congés des collaborateurs directs, en cours, à venir ou terminés depuis moins de 30 jours. */
    public List<Conge> congesEquipe(int n1Id) {
        return em.createQuery("select c from Conge c where c.salarie.superieurHierarchique.id = :n and c.fin >= :d order by c.debut", Conge.class)
                .setParameter("n", n1Id).setParameter("d", LocalDate.now().minusDays(30)).getResultList();
    }

    /** Tous les congés en cours, à venir ou terminés depuis moins de 30 jours (DCHT). */
    public List<Conge> congesRecents() {
        return em.createQuery("select c from Conge c where c.fin >= :d order by c.debut", Conge.class)
                .setParameter("d", LocalDate.now().minusDays(30)).getResultList();
    }

    /** Congés non annulés de toutes les personnes données qui recoupent [de, a] : pour geler les relances et décaler les échéances. */
    public Map<Integer, List<Conge>> congesParPersonne(LocalDate de, LocalDate a) {
        Map<Integer, List<Conge>> m = new HashMap<>();
        for (Conge c : em.createQuery("select c from Conge c where c.annule = false and c.debut <= :a and c.fin >= :d", Conge.class)
                .setParameter("d", de).setParameter("a", a).getResultList())
            m.computeIfAbsent(c.getSalarie().getId(), k -> new ArrayList<>()).add(c);
        return m;
    }

    /** Jours ouvrés (hors week-ends et jours fériés actifs) du congé compris dans [de, a], bornes incluses. */
    public static int joursOuvresDans(Conge c, LocalDate de, LocalDate a, List<cd.mura.hrx.entity.config.JourFerie> feries) {
        if (c == null || c.isAnnule() || de == null || a == null) return 0;
        LocalDate x = c.getDebut().isAfter(de) ? c.getDebut() : de, y = c.getFin().isBefore(a) ? c.getFin() : a;
        int n = 0;
        for (LocalDate d = x; !d.isAfter(y); d = d.plusDays(1)) if (CalendrierService.estOuvre(d, feries)) n++;
        return n;
    }

    /** Jours ouvrés de tout le congé. */
    public int joursOuvres(Conge c) { return c == null ? 0 : joursOuvresDans(c, c.getDebut(), c.getFin(), calendrier.actifs()); }

    /**
     * Échéance décalée d'autant de jours ouvrés que la personne a eu de jours ouvrés de congé dans les
     * {@value #FENETRE_DECALAGE_JOURS} jours qui la précèdent : un congé qui ne couvre qu'un week-end ou un férié ne décale rien,
     * et la nouvelle échéance tombe toujours un jour ouvré.
     */
    public static LocalDate echeanceDecalee(LocalDate echeance, List<Conge> conges, List<cd.mura.hrx.entity.config.JourFerie> feries) {
        if (echeance == null || conges == null || conges.isEmpty()) return echeance;
        int jours = 0;
        for (Conge c : conges) jours += joursOuvresDans(c, echeance.minusDays(FENETRE_DECALAGE_JOURS), echeance, feries);
        LocalDate d = echeance;
        while (jours > 0) { d = d.plusDays(1); if (CalendrierService.estOuvre(d, feries)) jours--; }
        return d;
    }

    public static boolean enCongeLe(List<Conge> conges, LocalDate jour) {
        return conges != null && conges.stream().anyMatch(c -> c.couvre(jour));
    }

    // ------------------------------------------------------------------ droits

    public boolean estDcht(Users u) {
        Users x = u == null ? null : em.find(Users.class, u.getId());
        if (x == null || x.getProfil() == null) return false;
        if (x.getProfil().getId() == ROOT_PROFIL_ID) return true;
        for (cd.mura.hrx.entity.config.Privilege p : privilegeDAO.findAllByProfil(x.getProfil()))
            if (p != null && p.getStatut() == 1 && ("EVAL_DCHT".equals(p.getCode()) || "ESSAI_DCHT".equals(p.getCode()))) return true;
        return false;
    }

    /** La personne elle-même, son N+1 direct ou la DCHT. */
    public boolean peutGerer(Users acteur, Users salarie) {
        if (acteur == null || salarie == null) return false;
        if (acteur.getId() == salarie.getId()) return true;
        Users s = em.find(Users.class, salarie.getId());
        if (s != null && s.getSuperieurHierarchique() != null && s.getSuperieurHierarchique().getId() == acteur.getId()) return true;
        return estDcht(acteur);
    }

    // ------------------------------------------------------------------ écriture

    /** Déclare un nouveau congé ou modifie un congé existant (non annulé, pas encore terminé). */
    public Conge enregistrer(Conge saisie, Users acteur) {
        if (saisie == null || saisie.getSalarie() == null) throw new IllegalArgumentException("Collaborateur requis");
        Users salarie = em.find(Users.class, saisie.getSalarie().getId());
        if (!peutGerer(acteur, salarie)) throw new SecurityException("Seuls la personne, son N+1 direct ou la DCHT peuvent déclarer cette absence");
        if (saisie.getDebut() == null || saisie.getFin() == null) throw new IllegalArgumentException("Indiquez les dates de début et de fin");
        if (saisie.getFin().isBefore(saisie.getDebut())) throw new IllegalArgumentException("La date de fin précède la date de début");
        if (joursOuvresDans(saisie, saisie.getDebut(), saisie.getFin(), calendrier.actifs()) == 0)
            throw new IllegalArgumentException("Cette période ne compte aucun jour ouvré (week-end ou jours fériés) : aucune absence à déclarer");
        if (saisie.getFin().isBefore(LocalDate.now())) throw new IllegalArgumentException("Cette absence est déjà terminée : seules les absences en cours ou à venir se déclarent");
        Users interim = saisie.getInterim() == null ? null : em.find(Users.class, saisie.getInterim().getId());
        if (interim != null) {
            if (interim.getId() == salarie.getId()) throw new IllegalArgumentException("L'intérim doit être assuré par une autre personne");
            if (interim.getStatut() != 1) throw new IllegalArgumentException("Le compte de l'intérim est inactif");
            Long absent = em.createQuery("select count(c) from Conge c where c.salarie.id = :i and c.annule = false and c.debut <= :f and c.fin >= :d", Long.class)
                    .setParameter("i", interim.getId()).setParameter("d", saisie.getDebut()).setParameter("f", saisie.getFin()).getSingleResult();
            if (absent > 0) throw new IllegalArgumentException(interim.getNomComplet() + " est lui-même absent sur une partie de cette période : choisissez un autre intérim");
        }
        Long chevauche = em.createQuery("select count(c) from Conge c where c.salarie.id = :u and c.annule = false and c.id <> :id and c.debut <= :f and c.fin >= :d", Long.class)
                .setParameter("u", salarie.getId()).setParameter("id", saisie.getId()).setParameter("d", saisie.getDebut()).setParameter("f", saisie.getFin()).getSingleResult();
        if (chevauche > 0) throw new IllegalArgumentException("Une autre absence est déjà déclarée sur une partie de cette période");

        boolean nouveau = saisie.getId() == 0;
        Conge c = nouveau ? new Conge() : em.find(Conge.class, saisie.getId());
        if (c == null || c.isAnnule()) throw new IllegalArgumentException("Absence introuvable ou annulée");
        Integer ancienInterim = c.getInterim() == null ? null : c.getInterim().getId();
        c.setSalarie(salarie); c.setDebut(saisie.getDebut()); c.setFin(saisie.getFin()); c.setInterim(interim);
        c.setMotif(saisie.getMotif()); c.setCommentaire(saisie.getCommentaire() == null || saisie.getCommentaire().isBlank() ? null : saisie.getCommentaire().trim());
        if (nouveau) { c.setDeclarePar(em.getReference(Users.class, acteur.getId())); c.setDateDeclaration(new Date()); em.persist(c); }
        else c = em.merge(c);
        em.flush();

        auditService.log(nouveau ? "CREATE" : "UPDATE", "Absences", "Conge", c.getId(), nouveau ? "Déclaration d'une absence" : "Modification d'une absence",
                salarie.getNomComplet() + " du " + c.getDebut() + " au " + c.getFin() + " (" + joursOuvres(c) + " jour(s) ouvré(s))" + (interim == null ? " - sans intérim" : " - intérim : " + interim.getNomComplet())
                        + (acteur.getId() == salarie.getId() ? "" : (nouveau ? " (déclarée par " : " (modifiée par ") + acteur.getNomComplet() + ")"), true);
        try {
            if (interim != null && !Objects.equals(ancienInterim, interim.getId())) notifications.congeInterimDesigne(c);
            if (nouveau && acteur.getId() != salarie.getId()) notifications.congeDeclarePourVous(c, acteur);
        } catch (Exception ex) { LOG.log(Level.WARNING, "Notification de congé", ex); }
        return c;
    }

    public void annuler(int congeId, Users acteur) {
        Conge c = em.find(Conge.class, congeId);
        if (c == null || c.isAnnule()) throw new IllegalArgumentException("Absence introuvable ou déjà annulée");
        if (!peutGerer(acteur, c.getSalarie())) throw new SecurityException("Seuls la personne, son N+1 direct ou la DCHT peuvent annuler cette absence");
        if (c.isTermine()) throw new IllegalArgumentException("Cette absence est terminée");
        if (c.isEnCours()) { c.setFin(LocalDate.now().minusDays(1)); if (c.getFin().isBefore(c.getDebut())) c.setAnnule(true); }   // retour anticipé : le congé s'arrête hier
        else c.setAnnule(true);
        em.merge(c);
        auditService.log("UPDATE", "Absences", "Conge", c.getId(), c.isAnnule() ? "Annulation d'une absence" : "Retour anticipé",
                c.getSalarie().getNomComplet() + " - " + c.getDebut() + " au " + c.getFin(), true);
    }

    // ------------------------------------------------------------------ notifications pendant le congé

    /** Trace un e-mail non remis à l'absent (redirigé vers {@code relai}, ou mis de côté si null). */
    public void differer(Conge c, Users destinataire, TypeNotification type, String sujet, Users relai) {
        NotificationDifferee n = new NotificationDifferee();
        n.setCongeId(c.getId()); n.setDestinataireId(destinataire.getId()); n.setType(type.name());
        n.setSujet(sujet.length() > 300 ? sujet.substring(0, 299) + "…" : sujet);
        if (relai != null) { n.setRelaiId(relai.getId()); n.setRelaiNom(relai.getNomComplet()); }
        em.persist(n);
    }

    public List<NotificationDifferee> differees(int congeId) {
        return em.createQuery("select n from NotificationDifferee n where n.congeId = :c order by n.date", NotificationDifferee.class).setParameter("c", congeId).getResultList();
    }

    /** Récapitulatif envoyé aux personnes rentrées de congé (fin avant aujourd'hui), une seule fois. Retourne le nombre d'e-mails. */
    public int envoyerRecapsRetour(LocalDate jour) {
        int n = 0;
        for (Conge c : em.createQuery("select c from Conge c where c.annule = false and c.recapEnvoye = false and c.fin < :j", Conge.class)
                .setParameter("j", jour).getResultList()) {
            if (congeLe(c.getSalarie().getId(), jour) != null) continue;   // reparti en congé : le récapitulatif attend son vrai retour
            c.setRecapEnvoye(true);
            List<NotificationDifferee> l = differees(c.getId());
            if (l.isEmpty()) continue;
            try { notifications.congeRecapRetour(c, l); n++; } catch (Exception ex) { LOG.log(Level.WARNING, "Récapitulatif de retour de congé " + c.getId(), ex); }
        }
        return n;
    }
}
