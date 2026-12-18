package cd.mura.hrx.bean.eval;

import cd.mura.hrx.bean.config.LoginBean;
import cd.mura.hrx.dao.config.UserDAO;
import cd.mura.hrx.entity.config.DemandeEquipe;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.service.EquipeService;
import cd.mura.hrx.utils.Dialogue;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;
import org.primefaces.PrimeFaces;

import java.io.Serializable;
import java.util.*;

/**
 * Constituer mon équipe : chaque utilisateur ajoute ses collaborateurs ou indique son N+1.
 * La personne sollicitée accepte ou refuse ; en attendant, le lien figure dans le mini-organigramme avec la mention « en attente de validation ».
 */
@Named
@ViewScoped
@Getter @Setter
public class ConstituerEquipeView implements Serializable {

    private static final long serialVersionUID = 1L;

    @Inject private LoginBean loginBean;
    @EJB private UserDAO userDAO;
    @EJB private EquipeService equipeService;
    @EJB private cd.mura.hrx.dao.config.DirectionDAO directionDAO;

    /** Directions actives proposées dans les fenêtres d'ajout et de modification. */
    private List<cd.mura.hrx.entity.config.Direction> directions;
    /** Direction proposée au collaborateur ajouté : par défaut la mienne (suggestion). */
    private Integer directionId;
    private Integer membreDirectionId;

    private Users moi;
    private Users monN1;
    private List<Users> directs = new ArrayList<>();
    private List<DemandeEquipe> enAttente = new ArrayList<>();
    private List<DemandeEquipe> historique = new ArrayList<>();

 /** Équipe de chacun de mes collaborateurs directs (N-2), pour l'organigramme. */
    private Map<Integer, List<Users>> sousEquipes = new HashMap<>();
    /** Nombre de N-2 affichés sous chaque collaborateur direct, les autres sont résumés par « + n autres ». */
    private static final int MAX_N2 = 6;

    /** Formulaire : "collaborateur" (ajouter à mon équipe) ou "n1" (indiquer mon N+1). */
    private String mode = "collaborateur";
    private Users choisi;
    private String fonction;
    private String sexe;
    private String message;
    /** Ajout : l'évaluation de fin de période d'essai du collaborateur a déjà été faite hors HRX. */
    private boolean essaiDejaFait;
    private boolean membreEssaiDejaFait;
    public boolean isEssaiDejaFaitProposable() { return "collaborateur".equals(mode) && cd.mura.hrx.service.PeriodeEssaiService.essaiDejaFaitProposable(choisi == null ? null : userDAO.findAccountById(choisi.getId())); }
    public boolean isMembreEssaiDejaFaitProposable() { return !membreStagiaire && cd.mura.hrx.service.PeriodeEssaiService.essaiDejaFaitProposable(membre); }
    /** Membre de mon équipe sous lequel placer le collaborateur ajouté (par défaut : moi). */
    private Integer n1CibleId;
    private List<Users> responsablesPossibles = new ArrayList<>();

    /** Membre de mon équipe en cours de modification directe. */
    private Users membre;
    /** Stagiaire : case, début et type de stage (fin = début + durée paramétrée). */
    private boolean membreStagiaire;
    private java.util.Date membreDebutStage;
    private String membreTypeStage;
    @jakarta.ejb.EJB private cd.mura.hrx.service.OrganisationService organisationStage;
    @jakarta.ejb.EJB private cd.mura.hrx.service.PeriodeEssaiService periodeEssaiStage;
    @jakarta.inject.Inject private cd.mura.hrx.service.AuditService auditStage;

    public String getFinStageCalculee() {
        int m = periodeEssaiStage.dureeStage();
        if (!membreStagiaire || membreDebutStage == null) return "Fin du stage : début + " + m + " mois (durée fixée par la DCHT).";
        java.time.LocalDate d = membreDebutStage.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate().plusMonths(m);
        return "Fin du stage : " + d.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + " (" + m + " mois). Vous l'évaluerez sur la fiche de fin de stage.";
    }
    private String membreFonction;
    private String membreSexe;
    private Date membrePriseFonction;
    /** Copie de travail portant le circuit d'évaluation du collaborateur en édition (le compte n'est modifié qu'à l'enregistrement). */
    private Users membreCircuit = new Users();
    private Integer membreN1Id;
    private List<Users> membrePlacements = new ArrayList<>();

    /** Demande ouverte dans le dialogue de réponse. */
    private DemandeEquipe demande;
    private String motifRefus;
    /** Collaborateurs affichés en période d'essai (essai en cours ou évaluation de fin d'essai attendue). */
    private Set<Integer> enEssai = new HashSet<>();
    public boolean essai(Users u) { return u != null && enEssai.contains(u.getId()); }

    @PostConstruct
    public void init() { charger(); }

    public void charger() {
        moi = userDAO.findAccountById(loginBean.getUsers().getId());
        monN1 = moi == null || moi.getSuperieurHierarchique() == null ? null : userDAO.findAccountById(moi.getSuperieurHierarchique().getId());
        directs = userDAO.findBySuperieur(moi.getId());
        sousEquipes = new HashMap<>();
        for (Users d : directs) sousEquipes.put(d.getId(), userDAO.findBySuperieur(d.getId()));
        List<Users> tous = new ArrayList<>(directs);
        sousEquipes.values().forEach(tous::addAll);
        enEssai = periodeEssaiStage.enPeriodeEssai(tous);
        enAttente = equipeService.enAttente(moi.getId());
        historique = equipeService.historique(moi.getId());
    }

    // ------------------------------------------------------------------ organigramme

    /** Demande en attente sur mon N+1 (je l'ai déclaré, ou quelqu'un veut m'ajouter à son équipe). */
    public DemandeEquipe getN1EnAttente() {
        return enAttente.stream().filter(d -> d.getCollaborateur().getId() == moi.getId()).findFirst().orElse(null);
    }
    /**
     * Collaborateurs en attente de rattachement à moi ou, à ma demande, à un membre de mon équipe plus éloigné qu'un direct
     * (ceux placés sous un direct s'affichent sous lui, voir {@link #enAttenteSous}).
     */
    public List<DemandeEquipe> getEquipeEnAttente() {
        return enAttente.stream().filter(d -> d.getN1().getId() == moi.getId()
                || (d.isPourUnAutre() && d.getDemandeur().getId() == moi.getId() && !sousEquipes.containsKey(d.getN1().getId()))).toList();
    }
    /** Équipe (N-2) d'un de mes collaborateurs directs, limitée à {@value #MAX_N2} personnes. */
    public List<Users> sousEquipe(Users direct) {
        List<Users> l = direct == null ? null : sousEquipes.get(direct.getId());
        return l == null ? List.of() : l.subList(0, Math.min(MAX_N2, l.size()));
    }
    /** Nombre de N-2 non affichés sous ce collaborateur direct. */
    public int sousEquipeMasques(Users direct) {
        List<Users> l = direct == null ? null : sousEquipes.get(direct.getId());
        return l == null ? 0 : Math.max(0, l.size() - MAX_N2);
    }
    /** Demandes en attente qui placeraient quelqu'un sous ce collaborateur direct. */
    public List<DemandeEquipe> enAttenteSous(Users direct) {
        return direct == null ? List.of() : enAttente.stream().filter(d -> !d.isDeclarationN1() && d.getN1().getId() == direct.getId()).toList();
    }
    /** Demandes que je dois accepter ou refuser. */
    public List<DemandeEquipe> getATraiter() { return enAttente.stream().filter(this::aMoiDeRepondre).toList(); }
    /** Demandes envoyées par moi, sans réponse. */
    public List<DemandeEquipe> getEnvoyees() { return enAttente.stream().filter(d -> d.getDemandeur().getId() == moi.getId()).toList(); }

    public boolean aMoiDeRepondre(DemandeEquipe d) { return d != null && d.isEnAttente() && d.getDestinataire().getId() == moi.getId(); }
    public String mentionAttente(DemandeEquipe d) { return aMoiDeRepondre(d) ? "À valider par vous" : "En attente de validation"; }

    public String initiales(Users u) {
        if (u == null) return "";
        String p = u.getPrenom() == null ? "" : u.getPrenom().trim(), n = u.getNom() == null ? "" : u.getNom().trim();
        return ((p.isEmpty() ? "" : p.substring(0, 1)) + (n.isEmpty() ? "" : n.substring(0, 1))).toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ demande

    public List<Users> completer(String q) { return equipeService.rechercher(q, moi.getId()); }

    public List<cd.mura.hrx.entity.config.Direction> getDirections() {
        if (directions == null) directions = directionDAO.findAllActif();
        return directions;
    }
    /** Ma direction, proposée par défaut à ceux que je place sous moi. */
    public Integer maDirectionId() { return moi == null || moi.getDirection() == null ? null : moi.getDirection().getId(); }
    public String getMaDirectionNom() { return moi == null || moi.getDirection() == null ? null : moi.getDirection().getNom(); }

    public void nouvelleDemande(String m) {
        mode = "n1".equals(m) ? "n1" : "collaborateur";
        choisi = null; fonction = null; sexe = null; message = null; essaiDejaFait = false;
        directionId = maDirectionId();
        n1CibleId = moi.getId();
        responsablesPossibles = "collaborateur".equals(mode) ? equipeService.perimetre(moi.getId()) : new ArrayList<>();
    }

    /** À la sélection d'un collaborateur : fonction et sexe actuels pré-remplis, modifiables par le N+1. */
    public void surChoix() {
        if (choisi == null) return;
        if ("collaborateur".equals(mode)) {
            // on ne place pas un collaborateur sous lui-même ni sous l'un de ses propres subordonnés (boucle)
            Set<Integer> exclus = new HashSet<>();
            for (Users x : equipeService.perimetre(choisi.getId())) exclus.add(x.getId());
            responsablesPossibles = new ArrayList<>();
            for (Users r : equipeService.perimetre(moi.getId())) if (!exclus.contains(r.getId())) responsablesPossibles.add(r);
            if (n1CibleId == null || exclus.contains(n1CibleId)) n1CibleId = moi.getId();
        }
        Users u = userDAO.findAccountById(choisi.getId());
        // suggestion : ma direction, à défaut celle qu'il a déjà
        directionId = maDirectionId() != null ? maDirectionId() : (u == null || u.getDirection() == null ? null : u.getDirection().getId());
        if (directionId == null && "collaborateur".equals(mode)) {   // ni lui ni moi : celle de mon équipe
            cd.mura.hrx.entity.config.Direction de = equipeService.directionEquipe(moi.getId(), choisi.getId());
            directionId = de == null ? null : de.getId();
        }
        fonction = u == null ? null : u.getFonction();
        sexe = u == null ? null : u.getSexe();
        essaiDejaFait = u != null && u.isEssaiDejaEvalue();
    }

    public void envoyer() {
        if (choisi == null) { Dialogue.erreur("Personne non choisie", "Recherchez la personne par son nom, son identifiant ou son matricule, puis sélectionnez-la dans la liste."); return; }
        try {
            boolean ajout = "collaborateur".equals(mode);
            DemandeEquipe d = equipeService.demander(moi, choisi.getId(), ajout, message, ajout ? fonction : null, ajout ? sexe : null, ajout ? n1CibleId : null, ajout ? directionId : null,
                    ajout && essaiDejaFait);
            PrimeFaces.current().ajax().addCallbackParam("ok", true);
            Dialogue.succes("Demande envoyée à " + d.getDestinataire().getNomComplet(),
                    "Elle (il) est prévenu(e) par e-mail et sur son tableau de bord. En attendant sa réponse, le lien figure dans votre organigramme avec la mention « en attente de validation ».");
            charger();
        } catch (cd.mura.hrx.service.EquipeException e) {
            Dialogue.erreur("Demande impossible", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ modification d'un membre

    public void ouvrirMembre(Users u) {
        membre = u == null ? null : userDAO.findAccountById(u.getId());
        if (membre == null) return;
        membreFonction = membre.getFonction();
        // sa direction ; à défaut, la mienne en suggestion
        membreDirectionId = membre.getDirection() != null ? Integer.valueOf(membre.getDirection().getId()) : maDirectionId();
        membreSexe = membre.getSexe();
        membrePriseFonction = membre.getPriseFonctionEffective();
        membreCircuit = new Users(); membreCircuit.setCircuitEvaluation(membre.getCircuitEvaluation());
        membreStagiaire = membre.isStagiaire();
        membreDebutStage = membre.isStagiaire() ? (membre.getDateDebutContrat() != null ? membre.getDateDebutContrat() : membre.getDateEmbauche()) : null;
        membreTypeStage = membre.getTypeStage();
        membreEssaiDejaFait = membre.isEssaiDejaEvalue();
        membreN1Id = membre.getSuperieurHierarchique() == null ? moi.getId() : membre.getSuperieurHierarchique().getId();
        Set<Integer> exclus = new HashSet<>();
        for (Users x : equipeService.perimetre(membre.getId())) exclus.add(x.getId());
        membrePlacements = new ArrayList<>();
        for (Users r : equipeService.perimetre(moi.getId())) if (!exclus.contains(r.getId())) membrePlacements.add(r);
    }

    public void enregistrerMembre() {
        if (membre == null) return;
        try {
            if (membreStagiaire && membreDebutStage == null) { Dialogue.erreur("Début du stage requis", "Indiquez la date de début du stage : la fin du stage en dépend."); return; }
            List<String> chg = equipeService.modifierMembre(moi, membre.getId(), membreFonction, membreSexe, membrePriseFonction, membreN1Id, membreCircuit.getCircuitEvaluation(),
                    membreDirectionId, true);
            String stage = organisationStage.majStage(membre.getId(), membreStagiaire, membreDebutStage, membreTypeStage);
            if (stage != null) { chg = new java.util.ArrayList<>(chg); chg.add(stage); }
            String essai = membreStagiaire ? null : periodeEssaiStage.majEssaiDejaFait(membre.getId(), membreEssaiDejaFait);
            if (essai != null) {
                chg = new java.util.ArrayList<>(chg); chg.add(essai);
                auditStage.updated("Équipe", "Users", membre.getId(), "Période d'essai : " + membre.getNomComplet(), essai);
            }
            PrimeFaces.current().ajax().addCallbackParam("ok", true);
            if (chg.isEmpty()) Dialogue.succes("Aucun changement", "Les informations de " + membre.getNomComplet() + " sont inchangées.");
            else Dialogue.succes("Modifications enregistrées", membre.getNomComplet() + " : " + String.join(" ; ", chg) + ". Les personnes concernées sont prévenues par e-mail.");
            membre = null;
            charger();
        } catch (cd.mura.hrx.service.EquipeException e) {
            Dialogue.erreur("Modification impossible", e.getMessage());
        }
    }

    public void retirerMembre() {
        if (membre == null) return;
        try {
            equipeService.retirerMembre(moi, membre.getId());
            PrimeFaces.current().ajax().addCallbackParam("ok", true);
            Dialogue.succes("Retiré(e) de votre équipe", membre.getNomComplet() + " n'a plus de N+1 dans HRX et en est prévenu(e) : il (elle) pourra indiquer son nouveau N+1. Son équipe le (la) suit.");
            membre = null;
            charger();
        } catch (cd.mura.hrx.service.EquipeException e) {
            Dialogue.erreur("Retrait impossible", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ réponse

    public void ouvrir(DemandeEquipe d) {
        demande = d == null ? null : equipeService.find(d.getId());
        motifRefus = null;
    }

    /** Le N+1 actuel de la personne concernée, qui sera remplacé en cas d'acceptation. */
    public Users getN1Actuel() {
        if (demande == null) return null;
        Users c = userDAO.findAccountById(demande.getCollaborateur().getId());
        return c == null || c.getSuperieurHierarchique() == null ? null : userDAO.findAccountById(c.getSuperieurHierarchique().getId());
    }
    /** Nombre de collaborateurs directs de l'autre personne (contexte pour décider). */
    public int nbDirectsDe(Users u) { return u == null ? 0 : userDAO.findBySuperieur(u.getId()).size(); }

    public void accepter() {
        if (demande == null) return;
        try {
            EquipeService.Acceptation a = equipeService.accepter(demande.getId(), moi);
            PrimeFaces.current().ajax().addCallbackParam("ok", true);
            DemandeEquipe d = a.demande();
            Dialogue.succes("Rattachement confirmé",
                    (d.isDeclarationN1() ? d.getCollaborateur().getNomComplet() + " fait désormais partie de votre équipe."
                                         : d.getN1().getNomComplet() + " est désormais votre N+1.")
                            + (a.integration() == null ? "" : " " + a.integration()));
            demande = null;
            // le lien hiérarchique a changé : la session doit le voir (menus, Mon équipe)
            loginBean.getUsers().setSuperieurHierarchique(userDAO.findAccountById(moi.getId()).getSuperieurHierarchique());
            charger();
        } catch (cd.mura.hrx.service.EquipeException e) {
            Dialogue.erreur("Acceptation impossible", e.getMessage());
            charger();
        }
    }

    public void refuser() {
        if (demande == null) return;
        try {
            equipeService.refuser(demande.getId(), moi, motifRefus);
            PrimeFaces.current().ajax().addCallbackParam("ok", true);
            Dialogue.succes("Demande refusée", demande.getDemandeur().getNomComplet() + " est prévenu(e) par e-mail. L'organigramme reste inchangé.");
            demande = null;
            charger();
        } catch (cd.mura.hrx.service.EquipeException e) {
            Dialogue.erreur("Refus impossible", e.getMessage());
            charger();
        }
    }

    public void annuler(DemandeEquipe d) {
        try {
            equipeService.annuler(d.getId(), moi);
            Dialogue.succes("Demande annulée", "La demande concernant " + (d.isDeclarationN1() ? d.getN1().getNomComplet() : d.getCollaborateur().getNomComplet()) + " est retirée.");
        } catch (cd.mura.hrx.service.EquipeException e) {
            Dialogue.erreur("Annulation impossible", e.getMessage());
        }
        charger();
    }
}
