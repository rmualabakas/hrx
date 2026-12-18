package cd.mura.hrx.bean.eval;

import cd.mura.hrx.bean.config.LoginBean;
import cd.mura.hrx.bean.config.PrivilegeBean;
import cd.mura.hrx.dao.config.UserDAO;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.config.Direction;
import cd.mura.hrx.entity.eval.*;
import cd.mura.hrx.service.AuditService;
import cd.mura.hrx.service.EvaluationService;
import cd.mura.hrx.service.FicheEvaluationExportService;
import jakarta.ejb.EJB;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Serializable;
import java.util.*;

/**
 * Fiche d'évaluation individuelle (MAF 159) : auto-évaluation du salarié, évaluation et appréciation du N+1,
 * visa du N+2, avis du directeur, validation DCHT.
 */
@Named
@ViewScoped
@Getter
@Setter
public class FicheView implements Serializable {

    private static final long serialVersionUID = 1L;

    @Inject private LoginBean loginBean;
    @EJB private cd.mura.hrx.service.ConfidentialiteService confidentialite;
    @EJB private cd.mura.hrx.service.CongeService conges;
    @EJB private cd.mura.hrx.service.auth.DocumentAuthService sceaux;
    @Inject private PrivilegeBean privilegeBean;
    @Inject private AuditService auditService;
    @Inject private FicheEvaluationExportService exportService;
    @EJB private EvaluationService service;
    @EJB private cd.mura.hrx.service.NotificationService notifications;
    @EJB private UserDAO userDAO;
    @EJB private cd.mura.hrx.dao.config.DirectionDAO directionDAO;
    @EJB private cd.mura.hrx.service.PeriodeEssaiService periodeEssai;
    @EJB private cd.mura.hrx.dao.eval.EvaluationDAO evaluationDAO;
    @EJB private cd.mura.hrx.dao.config.AppDAO appDAO;
    @Inject private cd.mura.hrx.service.recrutement.ClaudeCvService claude;
    /** Lignes préremplies par l'agent automatisé dans cette session (à vérifier) : ids d'ObjectifEvaluation. */
    private final java.util.Set<Integer> suggereesParIA = new java.util.HashSet<>();
    public boolean suggereParIA(ObjectifEvaluation o) { return o != null && suggereesParIA.contains(o.getId()); }
    /** Section II obligatoire : collaborateur en fin de période d'essai (essai terminé pendant l'exercice évalué, en cours ou non clos). */
    private boolean competencesObligatoires;
    /** Section II affichée : obligatoire, déjà renseignée, ou dépliée à la demande. */
    private boolean competencesAffichees;
    public boolean isCompetencesObligatoires() { return competencesObligatoires; }
    public boolean isCompetencesAffichees() { return competencesAffichees; }
    public void afficherCompetences() { competencesAffichees = true; }
    public void masquerCompetences() { if (!competencesObligatoires) competencesAffichees = false; }
    /** Section III (valeurs du Groupe) affichée : obligatoire, déjà renseignée, ou dépliée à la demande. */
    private boolean valeursAffichees;
    public boolean isValeursAffichees() { return valeursAffichees; }
    public void afficherValeurs() { valeursAffichees = true; }
    public void masquerValeurs() { if (!competencesObligatoires) valeursAffichees = false; }
    /** Libellé du bouton d'affichage : signale une section repliée qui contient déjà des niveaux. */
    public String libelleAfficher(String section, String base) {
        long n = e.getCriteres().stream().filter(c -> section.equals(c.getCritere().getSection()) && renseigne(c)).count();
        return n == 0 ? base : base + " (" + n + " renseigné" + (n > 1 ? "s" : "") + ")";
    }

    private boolean calculerCompetencesObligatoires() {
        Users s = userDAO.findAccountById(e.getSalarie().getId());
        if (s == null) return false;
        if (service.essaiNonClos(s.getId())) return true;
        java.time.LocalDate fin = cd.mura.hrx.service.PeriodeEssaiService.finEssai(s, periodeEssai.dureeMois());
        if (fin == null) return false;
        int exercice = e.getCampagne() == null ? java.time.Year.now().getValue() : e.getCampagne().getExercice();
        return !fin.isBefore(java.time.LocalDate.of(exercice, 1, 1));
    }
    private static boolean renseigne(EvaluationCritere c) { return c.getNiveau() != null && !c.getNiveau().isBlank() || c.getAutoNiveau() != null && !c.getAutoNiveau().isBlank(); }
    /** Compétences (II) et valeurs du Groupe (III) : à noter obligatoirement en fin de période d'essai seulement. */
    private boolean criteresComplets() {
        return !competencesObligatoires || e.getCriteres().stream().allMatch(c -> c.getNiveau() != null && !c.getNiveau().isBlank());
    }
    /** Directeur désigné de la direction du collaborateur (null si la direction n'en a pas). */
    private Users directeurAttendu;
    /** N+2 attendu : supérieur direct du N+1 (null s'il n'y en a pas). */
    private Users n2Attendu;
    private String directionSalarie;

    private Integer id;
    private Evaluation e;
    private boolean moi, n1, n2, directeur, dcht, superieur;
    /** La RH a choisi d'intervenir sur la fiche (sinon elle la consulte en lecture seule). */
    private boolean intervention;
    /** Personne dont j'assure l'intérim sur cette fiche (congé), ou null. */
    private String interimDe;
    private String motif;

    /** Lignes en édition (dialogues). */
    private TravailHorsObjectif travailEdit = new TravailHorsObjectif();
    private BesoinFormation formationEdit = new BesoinFormation();

    // chargement & droits
    /** Paramètre d'URL brut : tout ce qui n'est pas un entier positif est rejeté (id=2', id=abc, id=-1…). */
    public String getIdParam() { return id == null ? null : String.valueOf(id); }
    public void setIdParam(String v) { id = v != null && v.trim().matches("\\d{1,9}") ? Integer.valueOf(v.trim()) : -1; }

    /** Valeurs N+1 au chargement, pour détailler dans le journal ce que le directeur a corrigé. */
    private final Map<String, String> instantaneN1 = new HashMap<>();
    private static String valN1(ObjectifEvaluation o) { return o.isNonApplicableN1() ? "NA" : o.getRealisationN1() == null ? "—" : o.getRealisationN1() + " %"; }
    private void photographierN1() {
        instantaneN1.clear();
        for (ObjectifEvaluation o : e.getObjectifs()) instantaneN1.put("O" + o.getId(), valN1(o));
        for (EvaluationCritere c : e.getCriteres()) instantaneN1.put("C" + c.getId(), c.getNiveau() == null ? "—" : c.getNiveau());
    }
    private List<String> correctionsDirecteur() {
        List<String> l = new ArrayList<>();
        for (ObjectifEvaluation o : e.getObjectifs()) {
            String avant = instantaneN1.get("O" + o.getId()), apres = valN1(o);
            if (avant != null && !avant.equals(apres)) l.add("Objectif « " + court(o.getObjectif().getLibelle()) + " » : " + avant + " → " + apres);
        }
        for (EvaluationCritere c : e.getCriteres()) {
            String avant = instantaneN1.get("C" + c.getId()), apres = c.getNiveau() == null ? "—" : c.getNiveau();
            if (avant != null && !avant.equals(apres)) l.add("Compétence « " + court(c.getCritere().getLibelle()) + " » : " + avant + " → " + apres);
        }
        return l;
    }
    /** Commentaires retenus au chargement : toute modification est versionnée dans l'historique de la ligne. */
    private final Map<Integer, String> instantaneCommentaires = new HashMap<>();
    private void photographierCommentaires() {
        instantaneCommentaires.clear();
        for (ObjectifEvaluation o : e.getObjectifs()) instantaneCommentaires.put(o.getId(), s(o.getCommentaireRetenu()).trim());
    }
    private void historiserCommentaires() {
        if (!isRevisionN1()) return;   // seules les modifications de la hiérarchie sont versionnées (le brouillon du salarié ne l'est pas)
        Users me = loginBean.getUsers();
        String role = moi ? "salarié" : directeur ? "directeur" : n1 ? "N+1" : superieur ? "N+2" : dcht ? "DCHT" : "";
        String auteur = (me == null ? "" : me.getNomComplet()) + (role.isEmpty() ? "" : " (" + role + ")");
        for (ObjectifEvaluation o : e.getObjectifs()) {
            String avant = instantaneCommentaires.getOrDefault(o.getId(), ""), apres = s(o.getCommentaireRetenu()).trim();
            if (apres.isEmpty() || apres.equals(avant)) continue;
            // première version : le commentaire d'origine du collaborateur, s'il est remplacé
            if (o.getHistorique().isEmpty() && !s(o.getCommentaireSalarie()).isBlank() && !o.getCommentaireSalarie().trim().equals(apres))
                o.ajouterVersion(e.getDateSoumission(), e.getSalarie().getNomComplet() + " (salarié)", o.getCommentaireSalarie());
            o.ajouterVersion(new java.util.Date(), auteur, apres);
        }
    }

    private static String court(String v) { return v == null ? "" : v.length() > 70 ? v.substring(0, 70) + "…" : v; }

    public void charger() {
        Users me = loginBean.getUsers();
        if (id == null || id <= 0 || me == null) { redirect("/ui/mesEvaluations"); return; }
        e = service.charger(id);
        if (e == null) { redirect("/ui/mesEvaluations"); return; }
        Users s = e.getSalarie();
        moi = s.getId() == me.getId();
        n1 = e.getEvaluateur() != null && e.getEvaluateur().getId() == me.getId();
        Users chefN1 = e.getEvaluateur() == null ? null : userDAO.findAccountById(e.getEvaluateur().getId()).getSuperieurHierarchique();
        boolean interdit = !moi && confidentialite.interdit(me.getId(), s.getId());   // jamais la fiche d'un supérieur ni d'un collègue de même niveau
        n2 = !n1 && !interdit && (chefN1 != null && chefN1.getId() == me.getId() || estAuDessus(e.getEvaluateur(), me.getId()));
        // Directeur : relu en base (compte complet du salarié + direction fraîche), sans dépendre d'un proxy paresseux.
        Users sal = userDAO.findAccountById(s.getId());
        Direction dir = sal == null || sal.getDirection() == null ? null : directionDAO.find(sal.getDirection().getId());
        directionSalarie = dir == null || dir.getId() == 0 ? null : dir.getNom();
        int dirAttendu = service.directeurAttendu(e);   // tient compte du circuit propre au collaborateur
        directeurAttendu = dirAttendu <= 0 ? null : userDAO.findAccountById(dirAttendu);
        directeur = directeurAttendu != null && directeurAttendu.getId() == me.getId();
        // Intérims : le remplaçant d'un N+1, N+2 ou directeur en congé reçoit ses droits sur la fiche (son intervention est tracée « à la place »)
        interimDe = null;
        if (!moi && !n1 && !interdit) {
            // seulement sur une fiche qui attend l'action de la personne remplacée : une fiche close ou à une autre étape reste fermée
            boolean evaluee = Evaluation.EVALUEE.equals(e.getStatut());
            if (Evaluation.SOUMISE.equals(e.getStatut()) && e.getEvaluateur() != null && conges.remplace(me.getId(), e.getEvaluateur().getId()))
                interimDe = e.getEvaluateur().getNomComplet() + " (N+1)";
            if (evaluee && e.getDateAvisDirecteur() == null && !directeur && directeurAttendu != null && conges.remplace(me.getId(), directeurAttendu.getId())) {
                directeur = true; interimDe = directeurAttendu.getNomComplet() + " (directeur)"; }
            if (evaluee && e.getDateVisaN2() == null && !n2 && chefN1 != null && conges.remplace(me.getId(), chefN1.getId())) {
                n2 = true; if (interimDe == null) interimDe = chefN1.getNomComplet() + " (N+2)"; }
        }
        n2Attendu = chefN1;
        java.util.logging.Logger.getLogger(FicheView.class.getName()).info("HRX fiche " + e.getId() + " - rôles de " + me.getLogin() + " : moi=" + (s.getId() == me.getId())
                + " n1=" + (e.getEvaluateur() != null && e.getEvaluateur().getId() == me.getId()) + " directeur=" + directeur
                + " (direction salarié=" + directionSalarie + ", dirigée par=" + (directeurAttendu == null ? "personne" : directeurAttendu.getLogin()) + ")");
        dcht = (me.getProfil() != null && me.getProfil().getId() == 1) || privilegeBean.hasPrivilege("EVAL_DCHT");   // RH garant uniquement
        // N+2, N+n ou responsable de l'entité : pouvoir plus fort que celui du N+1 (évalue ou valide l'auto-évaluation à sa place)
        superieur = !moi && !n1 && (n2 || directeur || interimDe != null || service.estSuperieur(e, me.getId()));
        // Confidentialité : seul le RH voit la fiche d'un supérieur ou d'un collègue de même niveau, quel que soit le rôle tenu dans le circuit.
        if (interdit && !dcht || !moi && !n1 && !n2 && !directeur && !superieur && !dcht) { redirect("/ui/home"); return; }
        competencesObligatoires = calculerCompetencesObligatoires();
        // Sections II et III facultatives : toujours repliées à l'ouverture, même renseignées ; le bouton les affiche au besoin.
        competencesAffichees = competencesObligatoires;
        valeursAffichees = competencesObligatoires;
        if (isRevisionDirecteur()) photographierN1();
        photographierCommentaires();
        // Revue du N+1 après soumission : chaque ligne encore vide côté N+1 (ni %, ni NA) reprend l'auto-évaluation, à confirmer ou
        // corriger. Ligne par ligne, et non « tout ou rien » : une ligne NA, un commentaire déjà repris ou un brouillon partiel du N+1
        // ne doivent pas empêcher le préremplissage des autres lignes.
        if (isSaisieN1() && isStatut(Evaluation.SOUMISE)) {
            boolean copie = false;
            for (ObjectifEvaluation o : e.getObjectifs()) copie |= preremplirN1(o);
            for (EvaluationCritere c : e.getCriteres()) if (c.getNiveau() == null && c.getAutoNiveau() != null) { c.setNiveau(c.getAutoNiveau()); copie = true; }
            if (copie) { e = service.enregistrer(e); e = service.charger(e.getId()); }
        }
        // Ligne non atteinte à 100 % (ou NA) : le commentaire du collaborateur pré-remplit celui du N+1 / du directeur, qui le garde ou le modifie.
        if (isRevisionN1()) for (ObjectifEvaluation o : e.getObjectifs())
            if (s(o.getCommentaireN1()).isBlank() && !s(o.getCommentaireSalarie()).isBlank() && o.isCommentaireSalarieRequis()) o.setCommentaireN1(o.getCommentaireSalarie());
    }

    /**
     * Ligne sans valeur N+1 (ni %, ni NA) et renseignée par le salarié : reprend son % ou son NA, et son commentaire si le N+1
     * n'en a pas encore écrit. Renvoie vrai si la ligne a changé.
     */
    static boolean preremplirN1(ObjectifEvaluation o) {
        if (o.getRealisationN1() != null || o.isNonApplicableN1()) return false;
        if (o.getRealisationSalarie() == null && !o.isNonApplicableSalarie()) return false;
        o.setNonApplicableN1(o.isNonApplicableSalarie());
        o.setRealisationN1(o.isNonApplicableSalarie() ? null : o.getRealisationSalarie());
        if (o.getCommentaireN1() == null || o.getCommentaireN1().isBlank()) o.setCommentaireN1(o.getCommentaireSalarie());
        return true;
    }

    /** Reprend pour une ligne les valeurs du collaborateur (%, NA, commentaire) : le N+1 confirme ou modifie ensuite. */
    public void reprendre(ObjectifEvaluation o) {
        o.setNonApplicableN1(o.isNonApplicableSalarie());
        o.setRealisationN1(o.isNonApplicableSalarie() ? null : o.getRealisationSalarie());
        o.setCommentaireN1(o.getCommentaireSalarie());
    }
    public void confirmer(ObjectifEvaluation o) { reprendre(o); }
    public void confirmerTout() { for (ObjectifEvaluation o : e.getObjectifs()) reprendre(o); for (EvaluationCritere c : e.getCriteres()) if (c.getAutoNiveau() != null) c.setNiveau(c.getAutoNiveau()); info("Auto-évaluation reprise", "Les valeurs du collaborateur ont été recopiées dans votre colonne. Corrigez ce qui ne va pas, puis transmettez."); }
    /** Le N+1 a repris à l'identique la valeur du collaborateur. */
    public boolean isConfirme(ObjectifEvaluation o) {
        if (o.isNonApplicableN1() || o.isNonApplicableSalarie()) return o.isNonApplicableN1() == o.isNonApplicableSalarie();
        return o.getRealisationN1() != null && o.getRealisationN1().equals(o.getRealisationSalarie());
    }
    public boolean isEcart(ObjectifEvaluation o) { return (o.getRealisationN1() != null || o.isNonApplicableN1()) && !isConfirme(o) && (o.getRealisationSalarie() != null || o.isNonApplicableSalarie()); }
    public long getNbEcarts() { return e.getObjectifs().stream().filter(this::isEcart).count(); }

    // ------------------------------------------------------------------ préremplissage de l'auto-évaluation par l'agent automatisé
    /** L'évalué est le directeur désigné de sa direction : préremplissage par l'agent automatisé désactivé pour l'instant. */
    public boolean isEvalueDirecteur() { return directeurAttendu != null && e != null && directeurAttendu.getId() == e.getSalarie().getId(); }
    private boolean iaActive() { cd.mura.hrx.entity.config.App a = appDAO.findFirst(); return a != null && Boolean.TRUE.equals(a.getIaActive()); }
    /** Bouton « Préremplir depuis les évaluations liées » : pendant sa propre auto-évaluation, hors directeur, si l'agent est actif et qu'il y a des objectifs. */
    public boolean isPeutPreremplirIA() {
        return isSaisieSalarie() && !isEvalueDirecteur() && e != null && !e.getObjectifs().isEmpty() && iaActive();
    }

    private static String ligneObjectif(Objectif o) { return ligneObjectif(o.getLibelle(), o.getActivite(), o.getIndicateur(), o.getCible()); }
    private static String ligneObjectif(String libelle, String activite, String indicateur, String cible) {
        StringBuilder b = new StringBuilder(s(libelle).trim());
        if (!s(activite).isBlank()) b.append(" | activité : ").append(activite.trim());
        if (!s(indicateur).isBlank()) b.append(" | indicateur : ").append(indicateur.trim());
        if (!s(cible).isBlank()) b.append(" | cible : ").append(cible.trim());
        return b.toString();
    }

    /**
     * Préremplit les lignes d'objectifs encore vides de l'auto-évaluation à partir des objectifs déjà évalués (taux retenu) du
     * responsable direct et des collaborateurs directs de l'évalué, rapprochés sémantiquement par l'agent automatisé. Les valeurs
     * proposées restent modifiables et doivent être vérifiées avant soumission ; les lignes déjà renseignées ne sont jamais écrasées.
     */
    /** Préremplissage par l'agent : aucune erreur ne doit faire tomber la fiche (message, fiche relue en base). */
    public void preremplirDepuisLies() {
        try { preremplir(); }
        catch (Exception ex) {
            java.util.logging.Logger.getLogger(FicheView.class.getName()).log(java.util.logging.Level.WARNING,
                    "HRX préremplissage de la fiche " + (e == null ? "?" : e.getId()), ex);
            suggereesParIA.clear();
            try { e = service.charger(e.getId()); photographierCommentaires(); } catch (Exception ignored) { }
            Throwable c = ex; while (c.getCause() != null && c.getCause() != c) c = c.getCause();
            error("Préremplissage impossible", "Vos saisies n'ont pas été modifiées. " + (c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage()));
        }
    }

    private void preremplir() {
        if (!isPeutPreremplirIA()) { error("Préremplissage impossible", "Il n'est possible que pendant votre propre auto-évaluation."); return; }
        cd.mura.hrx.entity.config.App app = appDAO.findFirst();
        Users s = e.getSalarie();
        // sources : responsable direct + collaborateurs directs de l'évalué
        java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>();
        Users complet = userDAO.findAccountById(s.getId());
        Users resp = complet == null ? null : complet.getSuperieurHierarchique();
        if (resp != null) ids.add(resp.getId());
        for (Users c : userDAO.findBySuperieur(s.getId())) ids.add(c.getId());
        ids.remove(s.getId());
        List<cd.mura.hrx.dao.eval.ObjectifNote> lies = evaluationDAO.objectifsNotesDe(e.getCampagne().getId(), ids);
        if (lies.isEmpty()) { info("Rien à reprendre", "Aucun objectif déjà évalué chez votre responsable ou vos collaborateurs directs pour cette campagne. Faites-les évaluer d'abord."); return; }
        // lignes à remplir (vides côté salarié) ; les lignes déjà renseignées ou NA ne sont pas touchées
        StringBuilder moi = new StringBuilder();
        Map<Integer, ObjectifEvaluation> aRemplir = new java.util.LinkedHashMap<>();
        for (ObjectifEvaluation o : e.getObjectifs()) {
            if (o.getRealisationSalarie() != null || o.isNonApplicableSalarie()) continue;
            aRemplir.put(o.getId(), o);
            moi.append('[').append(o.getId()).append("] ").append(ligneObjectif(o.getObjectif())).append('\n');
        }
        if (aRemplir.isEmpty()) { info("Déjà renseigné", "Toutes vos lignes sont déjà remplies : rien à préremplir."); return; }
        StringBuilder autres = new StringBuilder();
        for (cd.mura.hrx.dao.eval.ObjectifNote o : lies) {
            String role = resp != null && o.salarieId() == resp.getId() ? "responsable" : "collaborateur";
            String taux = o.nonApplicableN1() ? "NA" : String.valueOf(o.realisationN1());
            autres.append("- ").append(o.nomComplet()).append(" (").append(role).append(") — ")
                  .append(ligneObjectif(o.libelle(), o.activite(), o.indicateur(), o.cible())).append(" — taux retenu : ").append(taux)
                  .append(s(o.commentaireN1()).isBlank() ? "" : " — commentaire : " + o.commentaireN1().trim()).append('\n');
        }
        try {
            var r = claude.rapprocherObjectifs(app, moi.toString(), autres.toString());
            suggereesParIA.clear();
            int remplis = 0;
            if (r != null && r.resultats() != null) for (var res : r.resultats()) {
                ObjectifEvaluation o = aRemplir.get(res.id());
                if (o == null || res.taux() < 0 || "FAIBLE".equalsIgnoreCase(res.confiance())) continue;
                o.setRealisationSalarie(Math.max(0, Math.min(100, res.taux())));
                if (!s(res.commentaire()).isBlank()) o.setCommentaireSalarie(res.commentaire().trim());
                suggereesParIA.add(o.getId());
                remplis++;
            }
            if (remplis == 0) { info("Aucune correspondance", "L'agent automatisé n'a trouvé, pour vos lignes vides, aucun objectif équivalent déjà évalué dans votre entourage."); return; }
            e = service.enregistrer(e); e = service.charger(e.getId());
            auditService.log("IA", "Évaluations", "Evaluation", e.getId(), "Préremplissage de l'auto-évaluation par l'agent automatisé",
                    s.getNomComplet() + " : " + remplis + " objectif(s) prérempli(s) depuis les évaluations du responsable et des collaborateurs", true);
            cd.mura.hrx.utils.Dialogue.succes("Auto-évaluation préremplie",
                    remplis + " objectif(s) proposé(s) à partir des évaluations de votre responsable et de vos collaborateurs directs. Chaque taux et commentaire est à vérifier avant de soumettre.");
        } catch (RuntimeException ex) {
            throw ex;   // traité par preremplirDepuisLies : message et fiche relue en base
        }
    }

    private boolean estAuDessus(Users u, int chefId) {
        if (u == null) return false;
        Set<Integer> vus = new HashSet<>();
        Users cur = userDAO.findAccountById(u.getId()).getSuperieurHierarchique();
        while (cur != null && vus.add(cur.getId())) {
            if (cur.getId() == chefId) return true;
            cur = userDAO.findAccountById(cur.getId()).getSuperieurHierarchique();
        }
        return false;
    }

    public boolean isStatut(String s) { return e != null && s.equals(e.getStatut()); }
    /** Le salarié renseigne son auto-évaluation tant qu'elle n'est pas soumise (ou après retour). */
    public boolean etape(String code) { return etapeSalarie(code); }
    private java.util.List<cd.mura.hrx.entity.eval.EtapeProcessus> processus;
    public java.util.List<cd.mura.hrx.entity.eval.EtapeProcessus> getProcessus() {
        if (processus == null) processus = service.processus(e, isVisaN2Requis() ? n2Attendu : null);
        return processus;
    }
    private boolean etapeSalarie(String etape) {
        if (e == null) return true;
        // évalué par le Directeur général lui-même : pas d'avis supplémentaire
        if (Users.ETAPE_DIRECTEUR.equals(etape) && isCircuitDg()) return directeurAttendu != null;
        return service.etape(e.getSalarie(), e.getEvaluateur(), etape);
    }
    /** Circuit Direction générale : N+1 membre de la DG, avis du Directeur général, DCHT. */
    public boolean isCircuitDg() { return service.isCircuitDg(e); }
    public String getTitreAvis() { return service.titreAvis(e); }
    private String destinataireAvis() { return isCircuitDg() ? "Directeur général" : "directeur"; }
    public String getLibelleTransmission() {
        return directeurAttendu != null ? "Transmettre au " + destinataireAvis() : etapeSalarie(Users.ETAPE_DCHT) ? "Transmettre à la DCHT" : "Finaliser l'évaluation";
    }
    public String getMessageTransmission() {
        if (directeurAttendu != null) return "La note /20 sera calculée et la fiche transmise " + (isCircuitDg() ? "au Directeur général (avis)" : "au N+2 (visa), au directeur (avis)") + (etapeSalarie(Users.ETAPE_DCHT) ? " puis à la DCHT (validation)" : ", dont l'avis la rendra définitive") + ". Vous pourrez la rouvrir tant qu'elle n'est pas validée.";
        if (etapeSalarie(Users.ETAPE_DCHT)) return "La note /20 sera calculée et la fiche transmise directement à la DCHT pour validation " + (isCircuitDg() ? "" : " (le circuit de ce collaborateur ne passe pas par le directeur)") + ". Vous pourrez la rouvrir tant qu'elle n'est pas validée.";
        return "La note /20 sera calculée et la fiche deviendra définitive : le circuit de ce collaborateur s'arrête à votre évaluation.";
    }
    /** Le circuit du collaborateur comporte une auto-évaluation (sinon pas de retour vers lui). */
    public boolean isAvecAutoEvaluation() { return e != null && etapeSalarie(Users.ETAPE_AUTO); }
    public String getParcoursLabel() {
        String p = e == null ? null : service.parcours(e);
        return p == null || p.isEmpty() ? "" : p.substring(0, 1).toLowerCase() + p.substring(1);
    }
    public String getCircuitLabel() { return e == null ? "" : isCircuitDg() ? service.parcours(e) : userDAO.findAccountById(e.getSalarie().getId()).getCircuitLabel(); }
    public boolean isCircuitComplet() { return e == null || !isCircuitDg() && userDAO.findAccountById(e.getSalarie().getId()).isCircuitComplet(); }
    public boolean isSaisieSalarie() { return moi && (isStatut(Evaluation.INITIEE) || isStatut(Evaluation.RETOURNEE)); }
    /** Le salarié peut commenter (« commentaires et propositions du salarié ») jusqu'à validation. */
    public boolean isCommentaireSalarie() { return moi && !isStatut(Evaluation.VALIDEE); }
    /** Le N+1 évalue après soumission ; il peut aussi évaluer une fiche non soumise (collaborateur absent). */
    /** Le supérieur évalue (ou valide l'auto-évaluation) à la place du N+1. */
    public boolean isALaPlaceDuN1() { return superieur && !n1 && isSaisieN1(); }
    public boolean isSuperieur() { return superieur; }
    public boolean isDirecteur() { return directeur; }
    public boolean isSaisieN1() { return (n1 || superieur || dcht && !moi && (!isConsultationRh() || intervention)) && isEtapeN1(); }
    private boolean isEtapeN1() { return isStatut(Evaluation.SOUMISE) || isStatut(Evaluation.INITIEE) || isStatut(Evaluation.RETOURNEE); }

    /**
     * RH (DCHT) sans autre rôle sur la fiche : elle consulte la fiche quel que soit son état, en lecture seule. L'ouverture ne
     * modifie rien (ni préremplissage, ni enregistrement automatique) ; pour évaluer à la place du N+1, elle le demande explicitement.
     */
    public boolean isConsultationRh() { return dcht && !moi && !n1 && !superieur && !directeur && interimDe == null; }
    /** Bouton « Intervenir à la place du N+1 » : consultation RH d'une fiche à l'étape du N+1. */
    public boolean isPeutIntervenirRh() { return isConsultationRh() && !intervention && e != null && isEtapeN1(); }

    public void intervenir() {
        if (!isPeutIntervenirRh()) return;
        intervention = true;
        auditService.log("UPDATE", "Évaluations", "Evaluation", e.getId(), "Intervention RH à la place du N+1",
                "Fiche de " + e.getSalarie().getNomComplet() + " (" + e.getStatutLabel() + ")", true);
        if (isStatut(Evaluation.SOUMISE)) {
            boolean copie = false;
            for (ObjectifEvaluation o : e.getObjectifs()) copie |= preremplirN1(o);
            for (EvaluationCritere c : e.getCriteres()) if (c.getNiveau() == null && c.getAutoNiveau() != null) { c.setNiveau(c.getAutoNiveau()); copie = true; }
            if (copie) { e = service.enregistrer(e); e = service.charger(e.getId()); }
        }
        photographierCommentaires();
    }
    /**
     * Visa N+2 : étape distincte seulement si le N+2 n'est pas le directeur. Quand le N+1 rapporte directement au directeur,
     * l'avis du directeur tient lieu de visa N+2 (pas de double signature). Seul le N+2 réel vise : ni le N+1, ni la DCHT.
     */
    public boolean isVisaN2Requis() { return n2Attendu != null && !isCircuitDg() && (directeurAttendu == null || n2Attendu.getId() != directeurAttendu.getId()); }
    public boolean isSaisieN2() { return n2 && !directeur && isVisaN2Requis() && isStatut(Evaluation.EVALUEE) && e.getDateVisaN2() == null; }
    /** Avis du directeur : le directeur de la direction ; la DCHT ne le remplace que si la direction n'a pas de directeur. */
    public boolean isSaisieDirecteur() { return (directeur || dcht && !moi && directeurAttendu == null) && isStatut(Evaluation.EVALUEE) && e.getDateAvisDirecteur() == null; }
    /** Le directeur désigné peut réviser l'évaluation du N+1 (pourcentages, NA, commentaires, compétences) tant qu'il n'a pas rendu son avis. */
    public boolean isRevisionDirecteur() { return directeur && isStatut(Evaluation.EVALUEE) && e.getDateAvisDirecteur() == null; }
    /** Colonne « N+1 » éditable : par le N+1 pendant l'évaluation, ou par le directeur en révision. */
    public boolean isRevisionN1() { return isSaisieN1() || isRevisionDirecteur(); }
    /** La DCHT ne clôture qu'après l'avis du directeur (sauf direction sans directeur). */
    public boolean isValidationDcht() { return dcht && !moi && isStatut(Evaluation.EVALUEE) && (directeurAttendu == null || e.getDateAvisDirecteur() != null); }
    /** Membre de la DCHT devant sa propre fiche, au stade de la validation : un collègue doit la valider. */
    public boolean isAttenteAutreDcht() { return dcht && moi && isStatut(Evaluation.EVALUEE) && (directeurAttendu == null || e.getDateAvisDirecteur() != null); }
    /** DCHT en attente de l'avis du directeur avant de pouvoir valider. */
    public boolean isAttenteDirecteurDcht() { return dcht && !directeur && isStatut(Evaluation.EVALUEE) && directeurAttendu != null && e.getDateAvisDirecteur() == null; }
    public boolean isLectureSeule() { return !isSaisieSalarie() && !isRevisionN1() && !isSaisieN2() && !isSaisieDirecteur() && !isCommentaireSalarie() && !isPeutRouvrirN1() && !isValidationDcht(); }

    // lecture
    public List<String> getFamillesII() { return familles("II"); }
    public List<String> getFamillesIII() { return familles("III"); }
    private List<String> familles(String section) {
        List<String> f = new ArrayList<>();
        for (EvaluationCritere c : e.getCriteres()) if (c.getCritere().getSection().equals(section) && !f.contains(c.getCritere().getFamille())) f.add(c.getCritere().getFamille());
        return f;
    }
    public List<EvaluationCritere> criteresDe(String famille) { return e.getCriteres().stream().filter(c -> c.getCritere().getFamille().equals(famille)).toList(); }
    public String familleLabel(String f) { return e.getCriteres().stream().filter(c -> c.getCritere().getFamille().equals(f)).findFirst().map(c -> c.getCritere().getFamilleLabel()).orElse(f); }
    public String niveauLabel(String n) { return EvaluationCritere.niveauLabel(n); }
    public List<String> getOrigines() { return List.of("EVALUATEUR", "EVALUE", "DIRECTEUR"); }
    public String origineLabel(String o) { return "EVALUE".equals(o) ? "Évalué" : "DIRECTEUR".equals(o) ? "Directeur" : "Évaluateur"; }
    public List<String> getNiveaux() { return List.of("A", "EA", "NA", "NM"); }
    public List<String> getNiveauxIII() { return List.of("A", "EA", "NA"); }

    /** Objectifs groupés par activité (ordre de la fiche de fixation). */
    public List<String> getActivites() {
        List<String> a = new ArrayList<>();
        for (ObjectifEvaluation o : e.getObjectifs()) { String k = s(o.getObjectif().getActivite()); if (!a.contains(k)) a.add(k); }
        return a;
    }
    public List<ObjectifEvaluation> objectifsDe(String activite) { return e.getObjectifs().stream().filter(o -> s(o.getObjectif().getActivite()).equals(activite)).toList(); }
    public List<BesoinFormation> formationsDe(String origine) { return e.getBesoinsFormation().stream().filter(b -> origine.equals(b.getOrigine())).toList(); }
    public boolean peutAjouterFormation(String origine) {
        return switch (origine) { case "EVALUE" -> isSaisieSalarie() || isCommentaireSalarie() && !isStatut(Evaluation.VALIDEE); case "DIRECTEUR" -> isSaisieDirecteur(); default -> isSaisieN1(); };
    }

    public Double getScoreApercu() {
        Evaluation tmp = new Evaluation(); tmp.setObjectifs(e.getObjectifs());
        service.calculer(tmp);
        return tmp.getScoreObjectifs();
    }
    public Double getNoteApercu() { Double p = getScoreApercu(); return p == null ? null : Math.round(Evaluation.noteSur20(p) * 10) / 10.0; }
    public String getAppreciationApercu() { Double n = getNoteApercu(); return n == null ? "" : Evaluation.appreciationPour(n); }
    public long getNbObjectifsNotes() { return e.getObjectifs().stream().filter(o -> o.isNonApplicableN1() || o.getRealisationN1() != null).count(); }
    public long getNbAutoEval() { return e.getObjectifs().stream().filter(o -> o.isNonApplicableSalarie() || o.getRealisationSalarie() != null).count(); }
    public long getNbNonApplicables() { return e.getObjectifs().stream().filter(ObjectifEvaluation::isNonApplicableN1).count(); }
    /** Bascule NA côté salarié : vide le pourcentage. */
    public void basculerNaSalarie(ObjectifEvaluation o) { if (o.isNonApplicableSalarie()) o.setRealisationSalarie(null); }
    /** Bascule NA côté N+1 : cocher vide le % ; décocher reprend le % du salarié s'il en a donné un (sinon le champ reste à saisir). */
    public void basculerNaN1(ObjectifEvaluation o) {
        if (o.isNonApplicableN1()) o.setRealisationN1(null);
        else if (o.getRealisationN1() == null && !o.isNonApplicableSalarie()) o.setRealisationN1(o.getRealisationSalarie());
    }

    public String getAnciennete() {
        Users u = e.getSalarie();
        if (u.getDateEmbauche() == null) return "—";
        var d = u.getDateEmbauche().toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        var p = java.time.Period.between(d, java.time.LocalDate.now());
        String a = p.getYears() > 0 ? p.getYears() + " an" + (p.getYears() > 1 ? "s" : "") : "", m = p.getMonths() > 0 ? p.getMonths() + " mois" : "";
        String r = a + (a.isEmpty() || m.isEmpty() ? "" : " et ") + m;
        return r.isEmpty() ? "moins d'un mois" : r;
    }
    public String initiales() {
        Users u = e.getSalarie(); String p = s(u.getPrenom()), n = s(u.getNom());
        return ((p.isEmpty() ? "" : p.substring(0, 1)) + (n.isEmpty() ? "" : n.substring(0, 1))).toUpperCase(Locale.ROOT);
    }

    // actions
    public void enregistrer() {
        if (!peutModifierFiche()) throw new SecurityException("Modification de la fiche non autorisée");
        historiserCommentaires();
        e = service.enregistrer(e); e = service.charger(e.getId()); photographierCommentaires();
        dernierBrouillon = new java.util.Date();
        info("Fiche enregistrée", "Vos saisies sont conservées en brouillon.");
    }

    /** Horodatage du dernier brouillon enregistré (manuel ou automatique), pour l'indicateur discret. */
    private java.util.Date dernierBrouillon;
    public java.util.Date getDernierBrouillon() { return dernierBrouillon; }
    /** L'enregistrement automatique en arrière-plan n'est actif que lorsque la fiche est modifiable à cette étape. */
    public boolean isAutoSaveActif() { return peutModifierFiche(); }

    /**
     * Enregistrement silencieux du brouillon pour la sauvegarde automatique en arrière-plan.
     * Ne lève jamais d'exception et n'affiche aucun message : il ne doit pas interrompre la saisie.
     */
    public void enregistrerAuto() {
        if (!peutModifierFiche()) return;
        try {
            historiserCommentaires();
            e = service.enregistrer(e); e = service.charger(e.getId()); photographierCommentaires();
            dernierBrouillon = new java.util.Date();
        } catch (Exception ex) {
            // Silencieux par principe : l'enregistrement en arrière-plan ne doit jamais interrompre la saisie.
            // La fiche est relue en base ; les valeurs encore à l'écran seront renvoyées au prochain enregistrement.
            java.util.logging.Logger.getLogger(FicheView.class.getName()).log(java.util.logging.Level.WARNING,
                    "HRX enregistrement automatique de la fiche " + (e == null ? "?" : e.getId()) + " différé", ex);
            try { e = service.charger(e.getId()); photographierCommentaires(); } catch (Exception ignored) { }
            org.primefaces.PrimeFaces.current().ajax().addCallbackParam("autosaveKo", true);
        }
    }

    public void soumettre() {
        if (!isSaisieSalarie()) return;
        List<String> manquants = e.getObjectifs().stream().filter(o -> !o.isAutoEvalComplete()).map(o -> o.getObjectif().getLibelle()).toList();
        if (!manquants.isEmpty()) { error("Auto-évaluation incomplète", "Renseignez un % (ou « Non applicable ») sur chaque objectif, avec un commentaire s'il n'est pas atteint à 100 % ou s'il est NA. À compléter : " + String.join(" ; ", manquants.stream().map(l -> l.length() > 60 ? l.substring(0, 60) + "…" : l).toList())); return; }
        String commentaires = commentairesSalarieManquants();
        if (commentaires != null) { error("Commentaires et propositions du salarié", commentaires); return; }
        historiserCommentaires();
        e = service.soumettre(e); e = service.charger(e.getId()); photographierCommentaires();
        auditService.updated("Évaluations", "Evaluation", e.getId(), "Auto-évaluation soumise au N+1", e.getSalarie().getNomComplet() + " : " + e.getCampagne().getLibelle());
        try { notifications.autoEvaluationSoumise(e); } catch (Exception ex) { /* la notification ne doit jamais bloquer le circuit */ }
        cd.mura.hrx.utils.Dialogue.succes("Auto-évaluation soumise", "Vous allez recevoir un accusé de réception par e-mail. Votre N+1 est prévenu.");
    }

    public void evaluer() {
        if (!isSaisieN1()) return;
        List<String> manquants = e.getObjectifs().stream().filter(o -> !o.isEvalN1Complete()).map(o -> o.getObjectif().getLibelle()).toList();
        if (!manquants.isEmpty()) { error("Évaluation incomplète", "Renseignez un % (ou « Non applicable ») sur chaque objectif, avec un commentaire s'il n'est pas à 100 %, s'il est NA ou si vous n'êtes pas d'accord avec le collaborateur. À compléter : " + String.join(" ; ", manquants.stream().map(l -> l.length() > 60 ? l.substring(0, 60) + "…" : l).toList())); return; }
        if (!criteresComplets()) { error("Compétences non notées", "Positionnez chaque compétence et chaque valeur (A, EA, NA) : elles sont obligatoires en fin de période d'essai."); return; }
        if (s(e.getCommentaireEvaluateur()).isBlank()) { error("Appréciation manquante", "Rédigez l'appréciation générale du supérieur hiérarchique direct."); return; }
        historiserCommentaires();
        boolean aLaPlace = superieur && !n1;
        e = service.evaluer(e, aLaPlace ? loginBean.getUsers() : null); e = service.charger(e.getId()); photographierCommentaires();
        auditService.updated("Évaluations", "Evaluation", e.getId(), aLaPlace ? "Évaluation transmise par " + loginBean.getUsers().getNomComplet() + " à la place du N+1" : "Évaluation du N+1 transmise", e.getSalarie().getNomComplet() + " - note " + e.getNoteGlobale() + "/20 (" + e.getAppreciation() + ")");
        try {
            Users chefN1 = e.getEvaluateur() == null ? null : userDAO.findAccountById(e.getEvaluateur().getId()).getSuperieurHierarchique();
            int dirId = service.directeurAttendu(e);
            Users dir = dirId <= 0 ? null : userDAO.findAccountById(dirId);
            if (dir != null && chefN1 != null && dir.getId() == chefN1.getId()) chefN1 = null;
            int auteur = loginBean.getUsers().getId();
            if (dir != null && dir.getId() == auteur) dir = null;          // le directeur a lui-même évalué : son avis est donné
            if (chefN1 != null && chefN1.getId() == auteur) chefN1 = null;
            notifications.evaluationTransmise(e, chefN1, dir, etapeSalarie(Users.ETAPE_DCHT));
        } catch (Exception ex) { /* notification best-effort */ }
        if (e.isFinalisee()) {
            try { notifications.ficheValidee(e, false); } catch (Exception ex) { }
            cd.mura.hrx.utils.Dialogue.succes("Évaluation finalisée", "Note " + e.getNoteGlobale() + "/20 : " + e.getAppreciation() + ". Le circuit de ce collaborateur s'arrête ici : la fiche est définitive.");
            return;
        }
        boolean versDcht = etapeSalarie(Users.ETAPE_DCHT);
        if (aLaPlace) {
            cd.mura.hrx.utils.Dialogue.succes("Évaluation transmise", "Note " + e.getNoteGlobale() + "/20 : " + e.getAppreciation() + ". Vous avez évalué à la place du N+1"
                    + (e.getDateAvisDirecteur() != null && e.getDirecteur() != null && e.getDirecteur().getId() == loginBean.getUsers().getId() ? " : votre évaluation vaut avis du directeur." : ".")
                    + " Le collaborateur" + (versDcht ? ", son N+1 et la DCHT" : " et son N+1") + " sont notifiés par e-mail.");
            return;
        }
        cd.mura.hrx.utils.Dialogue.succes("Évaluation transmise", "Note " + e.getNoteGlobale() + "/20 : " + e.getAppreciation() + ". "
                + (directeurAttendu == null ? "Le collaborateur et la DCHT sont notifiés par e-mail." : "Le collaborateur, " + (isCircuitDg() ? "le Directeur général" : "le N+2, le directeur") + (versDcht ? " et la DCHT" : "") + " sont notifiés par e-mail."));
    }

    public void retournerAuSalarie() {
        if (!isSaisieN1() || s(motif).isBlank()) { error("Motif requis", "Indiquez au collaborateur ce qu'il doit corriger."); return; }
        String m = motif;
        e = service.retourner(e, motif, true); e = service.charger(e.getId()); motif = null;
        auditService.updated("Évaluations", "Evaluation", e.getId(), "Fiche retournée au salarié", e.getSalarie().getNomComplet());
        try { notifications.ficheRetournee(e, true, m); } catch (Exception ex) { }
        cd.mura.hrx.utils.Dialogue.succes("Fiche retournée", "Le collaborateur peut corriger son auto-évaluation.");
    }

    public void viser() {
        if (!isSaisieN2()) return;
        e = service.viser(e, loginBean.getUsers(), e.getVisaN2()); e = service.charger(e.getId());
        auditService.updated("Évaluations", "Evaluation", e.getId(), "Visa du N+2", e.getSalarie().getNomComplet());
        cd.mura.hrx.utils.Dialogue.succes("Visa enregistré", "");
    }

    public void donnerAvis() {
        if (!isSaisieDirecteur()) return;
        List<String> corrections = List.of();
        if (isRevisionDirecteur()) {
            List<String> manquants = e.getObjectifs().stream().filter(o -> !o.isEvalN1Complete()).map(o -> court(o.getObjectif().getLibelle())).toList();
            if (!manquants.isEmpty()) { error("Évaluation incomplète", "Renseignez un % (ou « Non applicable ») sur chaque objectif, avec un commentaire s'il n'est pas à 100 %, s'il est NA ou s'il diffère de l'auto-évaluation. À compléter : " + String.join(" ; ", manquants)); return; }
            if (!criteresComplets()) { error("Compétences non notées", "Positionnez chaque compétence et chaque valeur (A, EA, NA) : elles sont obligatoires en fin de période d'essai."); return; }
            corrections = correctionsDirecteur();
            if (!corrections.isEmpty()) service.calculer(e);   // la note /20 suit les pourcentages révisés
        }
        if (isRevisionDirecteur()) historiserCommentaires();
        e = service.avisDirecteur(e, loginBean.getUsers(), e.getAvisDirecteur()); e = service.charger(e.getId()); photographierCommentaires();
        auditService.updated("Évaluations", "Evaluation", e.getId(), service.titreAvis(e), e.getSalarie().getNomComplet());
        if (!corrections.isEmpty())
            auditService.updated("Évaluations", "Evaluation", e.getId(), "Évaluation révisée par le directeur (" + corrections.size() + " correction" + (corrections.size() > 1 ? "s" : "") + ")",
                    e.getSalarie().getNomComplet() + " - nouvelle note " + e.getNoteGlobale() + "/20 (" + e.getAppreciation() + ")\n" + String.join("\n", corrections));
        if (e.isFinalisee()) try { notifications.ficheValidee(e, false); } catch (Exception ex) { }
        cd.mura.hrx.utils.Dialogue.succes(e.isFinalisee() ? "Avis enregistré, fiche finalisée" : "Avis enregistré", (e.isFinalisee() ? "" : "La fiche passe à la validation DCHT. ") + (corrections.isEmpty() ? "" : corrections.size() + " correction(s) apportée(s) à l'évaluation du N+1 ; note recalculée : " + e.getNoteGlobale() + "/20."));
    }

    /** Brouillon du directeur : enregistre ses corrections sans rendre l'avis. */
    public void enregistrerRevision() {
        if (!isRevisionDirecteur()) return;
        List<String> corrections = correctionsDirecteur();
        historiserCommentaires();
        e = service.enregistrer(e); e = service.charger(e.getId()); photographierCommentaires();
        if (!corrections.isEmpty())
            auditService.updated("Évaluations", "Evaluation", e.getId(), "Corrections du directeur (brouillon)", e.getSalarie().getNomComplet() + "\n" + String.join("\n", corrections));
        photographierN1();
        info("Corrections enregistrées", "Elles seront prises en compte (note recalculée) lorsque vous rendrez votre avis.");
    }

    public void valider() {
        if (!isValidationDcht()) return;
        e = service.valider(e, e.getCommentaireDcht(), loginBean.getUsers()); e = service.charger(e.getId());
        auditService.updated("Évaluations", "Evaluation", e.getId(), "Fiche validée par la DCHT", e.getSalarie().getNomComplet() + " : " + e.getCampagne().getLibelle());
        try { notifications.ficheValidee(e); } catch (Exception ex) { }
        cd.mura.hrx.utils.Dialogue.succes("Fiche validée", "L'évaluation est définitive et archivée.");
    }

    public void retournerAuN1() {
        if (!isValidationDcht() || s(motif).isBlank()) { error("Motif requis", "Précisez au N+1 l'anomalie à corriger."); return; }
        String m = motif;
        e = service.retourner(e, motif, false); e = service.charger(e.getId()); motif = null;
        auditService.updated("Évaluations", "Evaluation", e.getId(), "Fiche retournée au N+1 par la DCHT", e.getSalarie().getNomComplet());
        try { notifications.ficheRetournee(e, false, m); } catch (Exception ex) { }
        cd.mura.hrx.utils.Dialogue.succes("Fiche retournée au N+1", "");
    }

    /** Le N+1 reprend la main sur une fiche déjà transmise (avant validation DCHT). */
    public boolean isPeutRouvrirN1() {
        if (!isStatut(Evaluation.EVALUEE)) return false;
        return isMonEvaluation() || dcht && !moi;
    }
    /** J'ai fait cette évaluation (N+1, ou supérieur qui a évalué à sa place) ; sinon la DCHT intervient sur celle d'un autre. */
    public boolean isMonEvaluation() {
        return n1 || superieur && e.getEvaluePar() != null && e.getEvaluePar().getId() == loginBean.getUsers().getId();
    }
    /**
     * Retour d'absence : ce que l'intérim a fait sur cette fiche à ma place (évaluation N+1, avis du directeur, visa N+2), et que je
     * peux réviser tant que la DCHT n'a pas validé. Null si rien.
     */
    public String getFaitParMonInterim() {
        if (e == null || !isStatut(Evaluation.EVALUEE)) return null;
        int me = loginBean.getUsers().getId();
        if (n1 && e.getEvaluePar() != null && conges.aRemplace(e.getEvaluePar().getId(), me, e.getDateEvaluation()))
            return "évaluée par " + e.getEvaluePar().getNomComplet() + ", votre intérim, pendant votre absence";
        if (isPeutReviserAvis()) return "avis du directeur donné par " + e.getDirecteur().getNomComplet() + ", votre intérim, pendant votre absence";
        if (isPeutReviserVisa()) return "visa N+2 donné par " + e.getN2().getNomComplet() + ", votre intérim, pendant votre absence";
        return null;
    }
    public boolean isPeutReviserAvis() {
        int me = loginBean.getUsers().getId();
        return e != null && isStatut(Evaluation.EVALUEE) && e.getDateAvisDirecteur() != null && e.getDirecteur() != null && e.getDirecteur().getId() != me
                && directeurAttendu != null && directeurAttendu.getId() == me && conges.aRemplace(e.getDirecteur().getId(), me, e.getDateAvisDirecteur());
    }
    public boolean isPeutReviserVisa() {
        int me = loginBean.getUsers().getId();
        return e != null && isStatut(Evaluation.EVALUEE) && e.getDateVisaN2() != null && e.getN2() != null && e.getN2().getId() != me
                && n2Attendu != null && n2Attendu.getId() == me && conges.aRemplace(e.getN2().getId(), me, e.getDateVisaN2());
    }
    public void reviserApresInterim(boolean avis) {
        if (avis ? !isPeutReviserAvis() : !isPeutReviserVisa()) return;
        String par = (avis ? e.getDirecteur() : e.getN2()).getNomComplet();
        e = service.reviserApresInterim(e, loginBean.getUsers(), avis); e = service.charger(e.getId());
        processus = null;   // la frise des étapes est recalculée
        if (avis) photographierN1();
        auditService.updated("Évaluations", "Evaluation", e.getId(), (avis ? "Révision de l'avis du directeur" : "Révision du visa N+2") + " donné par l'intérim " + par,
                e.getSalarie().getNomComplet());
        cd.mura.hrx.utils.Dialogue.succes(avis ? "Avis rouvert" : "Visa rouvert", "Vous pouvez maintenant " + (avis ? "donner votre avis." : "viser la fiche."));
    }

    public void rouvrirN1() {
        if (!isPeutRouvrirN1()) return;
        boolean mienne = isMonEvaluation();
        e = service.rouvrirParN1(e); e = service.charger(e.getId()); processus = null;
        auditService.updated("Évaluations", "Evaluation", e.getId(), "Réouverture de l'évaluation par " + (mienne ? "le N+1" : "la DCHT"), e.getSalarie().getNomComplet());
        cd.mura.hrx.utils.Dialogue.succes("Évaluation rouverte", (mienne ? "Vous pouvez" : "Le N+1 peut") + " corriger puis transmettre de nouveau.");
    }
    public List<String> getNiveauxAtteinte() { return List.of("ATTEINTS", "MOYENNEMENT", "FAIBLEMENT", "NON_ATTEINTS"); }
    public List<String> getSouhaits() { return List.of("BIEN_POSTE", "ACCOMPAGNEMENT", "CHANGER_POSTE", "AUTRES"); }
    public String niveauAtteinteLabel(String v) { return Evaluation.niveauAtteinteLabel(v); }
    public String souhaitLabel(String v) { return Evaluation.souhaitLabel(v); }
    /** Message affiché quand un souhait coché vient d'en décocher un autre, incompatible. */
    private String souhaitExclu;
    public String getSouhaitExclu() { return souhaitExclu; }
    public List<String> getSouhaitsChoisis() { return e == null ? new ArrayList<>() : e.getSouhaits(); }
    /**
     * Souhaits cochés. « Bien dans son poste » exclut « Souhaite changer de poste » et « Autres souhaits » :
     * la case cochée en dernier l'emporte et les cases incompatibles sont décochées.
     */
    public void setSouhaitsChoisis(List<String> l) {
        souhaitExclu = null;
        if (e == null) return;
        List<String> avant = e.getSouhaits();
        List<String> apres = new ArrayList<>(l == null ? List.of() : l);
        // cases nouvellement cochées : elles l'emportent sur les cases déjà cochées qui leur sont incompatibles
        List<String> nouvelles = apres.stream().filter(x -> !avant.contains(x)).toList();
        List<String> retirees = new ArrayList<>();
        String garde = null;
        for (String n : nouvelles)
            for (String x : Evaluation.SOUHAITS_EXCLUSIFS.getOrDefault(n, java.util.Set.of()))
                if (apres.contains(x) && !nouvelles.contains(x) && !retirees.contains(x)) { retirees.add(x); garde = n; }
        apres.removeAll(retirees);
        String[] reste;   // plusieurs cases incompatibles cochées d'un coup : on garde la première
        while ((reste = Evaluation.souhaitsIncompatibles(apres)) != null) { apres.remove(reste[1]); retirees.add(reste[1]); garde = reste[0]; }
        if (!retirees.isEmpty())
            souhaitExclu = retirees.stream().map(x -> "« " + Evaluation.souhaitLabel(x) + " »").collect(java.util.stream.Collectors.joining(" et "))
                    + (retirees.size() > 1 ? " ont été décochés : ils ne sont pas compatibles" : " a été décoché : il n'est pas compatible")
                    + " avec « " + Evaluation.souhaitLabel(garde) + " ».";
        e.setSouhaits(apres);
    }
    /** Partie « Commentaires et propositions du salarié » : obligatoire pour soumettre l'auto-évaluation. Null si complète. */
    private String commentairesSalarieManquants() {
        List<String> l = e.getSouhaits();
        if (l.isEmpty()) return "Cochez au moins un choix (bien dans votre poste, besoin d'accompagnement, changer de poste, autres souhaits) dans la partie « Commentaires et propositions du salarié ».";
        String[] inc = Evaluation.souhaitsIncompatibles(l);
        if (inc != null) return "« " + Evaluation.souhaitLabel(inc[0]) + " » et « " + Evaluation.souhaitLabel(inc[1]) + " » ne peuvent pas être cochés ensemble.";
        if (isCommentaireTexteRequis() && s(e.getCommentaireSalarie()).isBlank()) return "Rédigez votre commentaire dans la partie « Commentaires et propositions du salarié » : votre point de vue, vos propositions ou vos souhaits.";
        return null;
    }
    public boolean isCommentairesSalarieRequis() { return isSaisieSalarie(); }
    /** Commentaire écrit obligatoire, sauf si le salarié se dit « Bien dans son poste ». */
    public boolean isCommentaireTexteRequis() { return isSaisieSalarie() && e != null && !e.aSouhait("BIEN_POSTE"); }

    public String getNiveauAtteinteSuggere() { Double p = getScoreApercu(); return p == null ? null : Evaluation.niveauAtteintePour(p); }

    public void retourner() { if (isValidationDcht()) retournerAuN1(); else retournerAuSalarie(); }

    // travaux hors objectifs
    public void nouveauTravail() { travailEdit = new TravailHorsObjectif(); travailEdit.setOrigine(isSaisieN1() && !moi ? "N1" : "SALARIE"); travailEdit.setOrdre(e.getTravauxHorsObjectifs().size() + 1); }
    public void modifierTravail(TravailHorsObjectif t) { travailEdit = t; }
    /* Les ajouts annexes (travaux, formations) sont enregistrés seuls, sans recharger la fiche :
       la saisie en cours du formulaire principal, non encore enregistrée, reste intacte. */
    public void enregistrerTravail() {
        if (!(isSaisieSalarie() || isSaisieN1())) throw new SecurityException("Modification des travaux non autorisée");
        if (s(travailEdit.getLibelle()).isBlank()) { error("Libellé requis", "Décrivez le travail réalisé."); return; }
        if (travailEdit.getId() == 0) {
            travailEdit.setEvaluation(e); service.persister(travailEdit);
            e.getTravauxHorsObjectifs().add(travailEdit);
        } else {
            TravailHorsObjectif m = service.fusionner(travailEdit);
            e.getTravauxHorsObjectifs().replaceAll(t -> t.getId() == m.getId() ? m : t);
        }
        info("Travail enregistré", travailEdit.getLibelle());
    }
    public void supprimerTravail(TravailHorsObjectif t) {
        if (!(isSaisieSalarie() || isSaisieN1()) || !appartientTravaux(t)) {
            throw new SecurityException("Suppression du travail non autorisée");
        }
        service.supprimer(TravailHorsObjectif.class, t.getId());
        e.getTravauxHorsObjectifs().removeIf(x -> x.getId() == t.getId());
    }

    // formations
    public void nouvelleFormation(String origine) { formationEdit = new BesoinFormation(); formationEdit.setOrigine(origine); }
    public void modifierFormation(BesoinFormation b) { formationEdit = b; }
    public void enregistrerFormation() {
        if (!peutAjouterFormation(s(formationEdit.getOrigine()))) {
            throw new SecurityException("Modification des formations non autorisée");
        }
        if (s(formationEdit.getIntitule()).isBlank()) { error("Intitulé requis", "Indiquez la formation demandée."); return; }
        if (!getOrigines().contains(s(formationEdit.getOrigine()))) formationEdit.setOrigine("EVALUATEUR");
        if (s(formationEdit.getPriorite()).isBlank()) formationEdit.setPriorite("MOYENNE");
        if (formationEdit.getId() == 0) {
            formationEdit.setEvaluation(e); service.persister(formationEdit);
            e.getBesoinsFormation().add(formationEdit);
        } else {
            BesoinFormation m = service.fusionner(formationEdit);
            e.getBesoinsFormation().replaceAll(b -> b.getId() == m.getId() ? m : b);
        }
        info("Souhait de formation enregistré", formationEdit.getIntitule());
    }
    public void supprimerFormation(BesoinFormation b) {
        if (b == null || !peutAjouterFormation(s(b.getOrigine())) || !appartientFormations(b)) {
            throw new SecurityException("Suppression de la formation non autorisée");
        }
        service.supprimer(BesoinFormation.class, b.getId());
        e.getBesoinsFormation().removeIf(x -> x.getId() == b.getId());
    }

    private boolean peutModifierFiche() {
        return e != null && (isSaisieSalarie() || isCommentaireSalarie() || isRevisionN1()
                || isSaisieN2() || isSaisieDirecteur() || isValidationDcht());
    }

    private boolean appartientTravaux(TravailHorsObjectif travail) {
        return travail != null && e != null && e.getTravauxHorsObjectifs().stream()
                .anyMatch(x -> x.getId() == travail.getId());
    }

    private boolean appartientFormations(BesoinFormation formation) {
        return formation != null && e != null && e.getBesoinsFormation().stream()
                .anyMatch(x -> x.getId() == formation.getId());
    }

    // exports
    // L'export enregistre d'abord la saisie en cours (fiche modifiable) puis part de l'état enregistré : le document
    // imprimé correspond exactement à la fiche certifiée par le sceau d'authentification.
    public StreamedContent getExportDocx() {
        enregistrerAuto();
        cd.mura.hrx.service.auth.Sceau s = sceau(cd.mura.hrx.entity.eval.DocumentAuthentifie.EVALUATION, e.getId(), "DOCX");
        byte[] data = exportService.docx(e, s);
        auditService.log("EXPORT", "Évaluations", "Evaluation", e.getId(), "Export Word de la fiche d'évaluation" + avecCode(s), e.getSalarie().getNomComplet(), true);
        return DefaultStreamedContent.builder().name(nomFichier("docx")).contentType("application/vnd.openxmlformats-officedocument.wordprocessingml.document").stream(() -> new ByteArrayInputStream(data)).build();
    }
    public StreamedContent getExportPdf() {
        enregistrerAuto();
        cd.mura.hrx.service.auth.Sceau s = sceau(cd.mura.hrx.entity.eval.DocumentAuthentifie.EVALUATION, e.getId(), "PDF");
        byte[] data = exportService.pdf(e, s);
        auditService.log("EXPORT", "Évaluations", "Evaluation", e.getId(), "Export PDF de la fiche d'évaluation" + avecCode(s), e.getSalarie().getNomComplet(), true);
        return DefaultStreamedContent.builder().name(nomFichier("pdf")).contentType("application/pdf").stream(() -> new ByteArrayInputStream(data)).build();
    }
    /** Émet le sceau d'authentification de l'export ; en cas d'échec, l'export part sans sceau (incident journalisé). */
    private cd.mura.hrx.service.auth.Sceau sceau(String type, int id, String format) {
        if (id == 0) return null;
        try { return sceaux.emettre(type, id, format, loginBean.getUsers()); }
        catch (Exception ex) { java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.WARNING, "Sceau d'authentification non émis pour " + type + " " + id, ex); return null; }
    }
    private static String avecCode(cd.mura.hrx.service.auth.Sceau s) { return s == null ? "" : " - code " + s.code(); }
    private String nomFichier(String ext) {
        String n = java.text.Normalizer.normalize(s(e.getSalarie().getNom()) + "_" + s(e.getSalarie().getPrenom()), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replaceAll("[^A-Za-z0-9_]+", "_");
        return "MAF159_Evaluation_" + (Campagne.FIN_ANNEE.equals(e.getCampagne().getType()) ? "FA" : "MP") + "_" + e.getCampagne().getExercice() + "_" + n + "." + ext;
    }

    private static String s(String v) { return v == null ? "" : v; }
    private void redirect(String url) {
        try { FacesContext ctx = FacesContext.getCurrentInstance(); ctx.getExternalContext().redirect(ctx.getExternalContext().getRequestContextPath() + url); ctx.responseComplete(); } catch (IOException ignored) { }
    }
    /** Messages de la fiche : fenêtre stylée (repli automatique sur un message classique hors ajax). */
    private void info(String t, String d) { cd.mura.hrx.utils.Dialogue.succes(t, d); }
    private void error(String t, String d) { cd.mura.hrx.utils.Dialogue.erreur(t, d); }
}
