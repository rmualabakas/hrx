package cd.mura.hrx.bean.config;

import cd.mura.hrx.dao.config.DirectionDAO;
import cd.mura.hrx.dao.config.ProfilDAO;
import cd.mura.hrx.dao.config.UserDAO;
import cd.mura.hrx.entity.config.Direction;
import cd.mura.hrx.entity.config.Profil;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.include.UpdatableBCrypt;
import cd.mura.hrx.service.AuditService;
import cd.mura.hrx.service.AuthorizationService;
import cd.mura.hrx.service.LdapAccountStatusService;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.security.SecureRandom;
import java.util.*;

/** Écran « Utilisateurs » */
@Named
@ViewScoped
@Getter
@Setter
public class UserAdminView implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final UpdatableBCrypt BCRYPT = new UpdatableBCrypt(11);
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    @Inject private LoginBean loginBean;
    @Inject private AuditService auditService;
    @Inject private AuthorizationService authorization;
    @EJB private UserDAO userDAO;
    @EJB private ProfilDAO profilDAO;
    @EJB private DirectionDAO directionDAO;
    @EJB private LdapAccountStatusService ldapAccountStatusService;
    @EJB private cd.mura.hrx.dao.eval.ModeleFicheDAO modeleFicheDAO;
    @EJB private cd.mura.hrx.service.EvaluationService evaluationService;

    private List<Users> users = new ArrayList<>();
    private List<Profil> profils = new ArrayList<>();
    private List<Direction> directions = new ArrayList<>();

    /** Filtres. */
    private String recherche = "";
    private Integer filtreProfilId;
    private Integer filtreDirectionId;
    private String filtreStatut = "actifs"; // actifs | inactifs | tous

    /** Fiche en cours (création ou modification). */
    @jakarta.ejb.EJB private cd.mura.hrx.service.PeriodeEssaiService periodeEssai;
    private Users edit = new Users();
    private Integer editProfilId;
    private Integer editDirectionId;
    private Integer editSuperieurId;
    private boolean editEvaluable = true;

    /** Réinitialisation de mot de passe. */
    private Users cible;
    private String nouveauMdp;
    private boolean forcerChangement = true;

    @PostConstruct
    public void init() {
        profils = profilDAO.findAllActive();
        directions = directionDAO.findAllActif();
        load();
    }

    public void load() { users = userDAO.findAll(); }

    // Liste

    public List<Users> getUsersFiltres() {
        String q = recherche == null ? "" : recherche.trim().toLowerCase(Locale.ROOT);
        return users.stream()
                .filter(u -> "tous".equals(filtreStatut) || ("inactifs".equals(filtreStatut) ? u.getStatut() == 0 : u.getStatut() == 1))
                .filter(u -> filtreProfilId == null || (u.getProfil() != null && u.getProfil().getId() == filtreProfilId))
                .filter(u -> filtreDirectionId == null || (u.getDirection() != null && u.getDirection().getId() == filtreDirectionId))
                .filter(u -> q.isEmpty() || contient(u, q))
                .toList();
    }

    private static boolean contient(Users u, String q) {
        return (s(u.getNom()) + " " + s(u.getPrenom()) + " " + s(u.getPostnom()) + " " + s(u.getLogin()) + " " + s(u.getEmail()) + " " + s(u.getMatricule()) + " " + s(u.getFonction()))
                .toLowerCase(Locale.ROOT).contains(q);
    }
    private static String s(String v) { return v == null ? "" : v; }

    public long getNbActifs() { return users.stream().filter(u -> u.getStatut() == 1).count(); }
    public long getNbInactifs() { return users.stream().filter(u -> u.getStatut() == 0).count(); }
    public long getNbEvaluables() { return users.stream().filter(u -> u.getStatut() == 1 && u.getEvaluable() == 1).count(); }

    public String initiales(Users u) {
        String p = s(u.getPrenom()), n = s(u.getNom());
        return ((p.isEmpty() ? "" : p.substring(0, 1)) + (n.isEmpty() ? "" : n.substring(0, 1))).toUpperCase(Locale.ROOT);
    }

    /** Candidats N+1 : actifs, hors l'utilisateur lui-même. */
    public List<Users> getSuperieursPossibles() {
        return users.stream().filter(u -> u.getStatut() == 1 && (edit == null || u.getId() != edit.getId())).toList();
    }

    // Fiche

    /** Fin de période d'essai calculée (début du contrat + durée paramétrée), affichée quand aucune date n'est saisie. */
    public String getFinEssaiCalculee() {
        if (edit == null || edit.isSansPeriodeEssai()) return "";
        Date d = edit.getDateFinEssai();
        edit.setDateFinEssai(null);
        java.time.LocalDate f = cd.mura.hrx.service.PeriodeEssaiService.finEssai(edit, periodeEssai.dureeMois());
        edit.setDateFinEssai(d);
        return f == null ? "" : "calculée : " + f.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    /** Case « évaluation de fin d'essai déjà faite » : contrat commencé il y a moins de 12 mois, ou case déjà cochée. */
    public boolean isEssaiDejaFaitProposable() { return cd.mura.hrx.service.PeriodeEssaiService.essaiDejaFaitProposable(edit); }

    /** Fin de stage calculée (début du stage + durée paramétrée), affichée quand aucune date n'est saisie. */
    public String getFinStageCalculee() {
        if (edit == null || !edit.isStagiaire()) return "";
        java.time.LocalDate d = cd.mura.hrx.service.PeriodeEssaiService.debutContrat(edit);
        return d == null ? "" : "calculée : " + d.plusMonths(periodeEssai.dureeStage()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    /** Un stagiaire est évalué en fin de stage, hors campagnes : il n'est pas « évaluable » ; il le redevient s'il est embauché. */
    public void contratModifie() {
        if (edit == null) return;
        if (edit.isStagiaire()) { editEvaluable = false; edit.setSansPeriodeEssai(true); edit.setDateFinEssai(null); }
        else if (!editEvaluable) { editEvaluable = true; edit.setSansPeriodeEssai(false); }
    }

    public void nouveau() {
        edit = new Users();
        priseParDefaut = true;
        editProfilId = profils.stream().filter(p -> Boolean.TRUE.equals(p.getProfilParDefaut())).map(Profil::getId).findFirst().orElse(null);
        editDirectionId = null; editSuperieurId = null; editEvaluable = true;
    }

    public void modifier(Users u) {
        edit = userDAO.findAccountById(u.getId());
        if (edit == null) edit = u;
        editProfilId = edit.getProfil() == null ? null : edit.getProfil().getId();
        editDirectionId = edit.getDirection() == null ? null : edit.getDirection().getId();
        editSuperieurId = edit.getSuperieurHierarchique() == null ? null : edit.getSuperieurHierarchique().getId();
        editEvaluable = edit.getEvaluable() == 1;
        priseParDefaut = edit.getDatePriseFonction() == null;
        if (priseParDefaut) edit.setDatePriseFonction(edit.getDateEmbauche());   // par défaut : la date d'embauche
    }

    /** La prise de fonction suit la date d'embauche tant qu'elle n'a pas été saisie à part. */
    private boolean priseParDefaut = true;
    public void embaucheModifiee() {
        if (priseParDefaut || edit.getDatePriseFonction() == null) { edit.setDatePriseFonction(edit.getDateEmbauche()); priseParDefaut = true; }
    }
    public void priseModifiee() { priseParDefaut = false; }

    public void enregistrer() {
        authorization.requirePrivilege("USR_EDIT");
        boolean creation = edit.getId() == 0;
        if (edit.getDatePriseFonction() == null) edit.setDatePriseFonction(edit.getDateEmbauche());
        edit.setNom(s(edit.getNom()).trim().toUpperCase(Locale.ROOT));
        edit.setPrenom(s(edit.getPrenom()).trim());
        edit.setPostnom(s(edit.getPostnom()).trim().isEmpty() ? null : s(edit.getPostnom()).trim());
        edit.setEmail(s(edit.getEmail()).trim().toLowerCase(Locale.ROOT));
        edit.setLogin(s(edit.getLogin()).trim().toLowerCase(Locale.ROOT));
        if (edit.getNom().isEmpty() || edit.getPrenom().isEmpty() || edit.getLogin().isEmpty() || edit.getEmail().isEmpty()) {
            error("Champs obligatoires", "Nom, prénom, identifiant et e-mail sont requis."); return;
        }
        if (editProfilId == null) { error("Profil requis", "Choisissez un profil."); return; }
        if (!creation) { Users enBase = userDAO.findUserById(edit.getId()); if (enBase != null) edit.setAvatar(enBase.getAvatar()); }   // la photo est gérée par le collaborateur
        Users dbl = userDAO.findUserByLoginEmail(edit.getEmail());
        if (dbl != null && dbl.getId() != edit.getId()) { error("E-mail déjà utilisé", "Un autre compte utilise " + edit.getEmail()); return; }
        dbl = userDAO.findUserByLoginEmail(edit.getLogin());
        if (dbl != null && dbl.getId() != edit.getId()) { error("Identifiant déjà utilisé", "Un autre compte utilise " + edit.getLogin()); return; }
        if (editSuperieurId != null && editSuperieurId == edit.getId()) { error("N+1 invalide", "Un collaborateur ne peut pas être son propre supérieur."); return; }
        // Matricule facultatif ; s'il est saisi, il doit être unique.
        edit.setMatricule(s(edit.getMatricule()).trim().isEmpty() ? null : s(edit.getMatricule()).trim());
        dbl = userDAO.findAutreParMatricule(edit.getMatricule(), edit.getId());
        if (dbl != null) { error("Matricule déjà utilisé", "Le matricule " + edit.getMatricule() + " est déjà attribué à " + dbl.getNomComplet() + "."); return; }

        edit.setProfil(profilDAO.findById(editProfilId));
        edit.setDirection(editDirectionId == null ? null : directionDAO.find(editDirectionId));
        edit.setSuperieurHierarchique(editSuperieurId == null ? null : userDAO.getReferenceById(editSuperieurId));
        edit.setEvaluable(editEvaluable ? 1 : 0);
        if (!edit.etape(Users.ETAPE_N1) && !edit.etape(Users.ETAPE_DIRECTEUR)) {
            error("Circuit d'évaluation incomplet", "Cochez au moins le N+1 ou le directeur : quelqu'un doit évaluer ce collaborateur."); return;
        }
        if (!Users.FICHE_STANDARD.equals(edit.getFicheEvaluation()) && !Users.FICHE_DG.equals(edit.getFicheEvaluation())) edit.setFicheEvaluation(null);
        if (!Users.CDI.equals(edit.getTypeContrat()) && !Users.CDD.equals(edit.getTypeContrat()) && !Users.STAGE.equals(edit.getTypeContrat())) edit.setTypeContrat(null);
        if (edit.isStagiaire()) {
            Date debut = edit.getDateDebutContrat() != null ? edit.getDateDebutContrat() : edit.getDateEmbauche();
            if (debut == null) { error("Début du stage requis", "Indiquez la date d'embauche ou le début du stage en cours : la fin du stage en dépend."); return; }
            if (edit.getDateFinContrat() != null && !edit.getDateFinContrat().after(debut)) { error("Dates du stage incohérentes", "La fin du stage doit être postérieure à son début."); return; }
            edit.setDateLimiteContrat(null);
            if (edit.getNbProrogations() < 0) edit.setNbProrogations(0);
            if (!Users.STAGE_ACADEMIQUE.equals(edit.getTypeStage()) && !Users.STAGE_PROFESSIONNEL.equals(edit.getTypeStage())) edit.setTypeStage(null);
            edit.setSansPeriodeEssai(true);
            edit.setEvaluable(0);   // hors campagnes annuelles : évaluation de fin de stage
        } else if (edit.isCdd()) {
            if (edit.getDateFinContrat() == null) { error("Échéance du CDD requise", "Indiquez la date de fin du CDD : elle déclenche l'évaluation de fin de contrat."); return; }
            Date debut = edit.getDateDebutContrat() != null ? edit.getDateDebutContrat() : edit.getDateEmbauche();
            if (debut != null && !edit.getDateFinContrat().after(debut)) { error("Dates du contrat incohérentes", "La fin du CDD doit être postérieure à son début."); return; }
            if (edit.getDateLimiteContrat() != null && edit.getDateLimiteContrat().before(edit.getDateFinContrat())) { error("Date limite incohérente", "La date limite légale ne peut pas précéder l'échéance du CDD."); return; }
            if (edit.getNbProrogations() < 0) edit.setNbProrogations(0);
        } else {
            edit.setDateFinContrat(null); edit.setDateLimiteContrat(null); edit.setNbProrogations(0);
        }
        if (edit.isSansPeriodeEssai()) edit.setDateFinEssai(null);
        if (edit.isStagiaire() || edit.isSansPeriodeEssai()) edit.setEssaiDejaEvalue(false);
        edit.setDateMaj(new Date());

        String mdpInitial = null;
        boolean ok;
        if (creation) {
            mdpInitial = genererMotDePasse();
            edit.setPassword(BCRYPT.hash(mdpInitial));
            edit.setPassChange(1);
            edit.setStatut(1);
            edit.setEditable(1);
            edit.setCreePar(loginBean.getUsers().getId());
            edit.setDateCreation(new Date());
            Users saved = userDAO.persist(edit);
            ok = saved != null && saved.getId() > 0;
        } else {
            ok = userDAO.merge(edit) == 1;
        }
        if (ok) {
            auditService.log(creation ? "CREATE" : "UPDATE", "Administration", "Users", edit.getId(),
                    (creation ? "Création" : "Modification") + " du compte", edit.getLogin() + " - profil " + edit.getProfil().getNom()
                            + " - circuit : " + edit.getCircuitLabel() + (edit.isMembreDg() ? " - membre de la DG" : "")
                            + (edit.getFicheEvaluation() == null ? "" : " - fiche imposée : " + edit.getFicheEvaluation()), true);
            if (!creation) try { evaluationService.appliquerCircuit(edit.getId()); } catch (Exception ex) { /* sans effet sur l'enregistrement du compte */ }
            int essaisRetires = 0;
            if (!creation && edit.isEssaiSansObjet()) {
                try { essaisRetires = periodeEssai.retirerEssaisSansObjet(edit.getId()); }
                catch (Exception ex) { java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.WARNING, "Évaluation d'essai non retirée", ex); }
                if (essaisRetires > 0) auditService.log("DELETE", "Évaluations", "EvaluationEssai", edit.getId(),
                        "Évaluation de fin de période d'essai retirée : " + (edit.isSansPeriodeEssai() ? "collaborateur sans période d'essai" : "évaluation déjà faite hors HRX"),
                        edit.getPrenom() + " " + edit.getNom(), true);
            }
            if (essaisRetires > 0) {
                cd.mura.hrx.utils.Dialogue.succes("Compte mis à jour", edit.getPrenom() + " " + edit.getNom()
                        + (edit.isSansPeriodeEssai() ? " est sans période d'essai" : " a déjà fait son évaluation de fin de période d'essai hors HRX")
                        + " : l'évaluation de fin de période d'essai qui était en cours a été retirée. Il (elle) redevient éligible aux campagnes annuelles.");
            } else if (creation) {
                cd.mura.hrx.utils.Dialogue.succes("Compte créé", edit.getPrenom() + " " + edit.getNom() + " - mot de passe initial : " + mdpInitial + " (à changer à la première connexion ; sans effet pour un compte réseau).");
            } else {
                info("Compte mis à jour", edit.getPrenom() + " " + edit.getNom());
            }
            load();
            edit = new Users();
        } else {
            error("Enregistrement impossible", "Vérifiez les informations saisies.");
        }
    }

    /** Fiche d'évaluation qui s'appliquera à ce collaborateur, et pourquoi (selon l'état enregistré). */
    public String getExplicationFiche() {
        try { return edit == null || edit.getId() == 0 ? null : modeleFicheDAO.explicationFiche(edit); } catch (Exception e) { return null; }
    }

    public void basculerStatut(Users u) {
        authorization.requirePrivilege("USR_EDIT");
        if (u.getId() == loginBean.getUsers().getId()) { error("Action refusée", "Vous ne pouvez pas désactiver votre propre compte."); return; }
        u.setStatut(u.getStatut() == 1 ? 0 : 1);
        u.setDateMaj(new Date());
        if (userDAO.merge(u) == 1) {
            auditService.log("STATUS_CHANGE", "Administration", "Users", u.getId(), u.getStatut() == 1 ? "Compte activé" : "Compte désactivé", u.getLogin(), true);
            info(u.getStatut() == 1 ? "Compte activé" : "Compte désactivé", u.getPrenom() + " " + u.getNom());
            load();
        }
    }

    public void supprimer(Users u) {
        authorization.requirePrivilege("USR_EDIT");
        if (u.getId() == loginBean.getUsers().getId()) { error("Action refusée", "Vous ne pouvez pas supprimer votre propre compte."); return; }
        try {
            if (userDAO.remove(u) == 1) {
                auditService.deleted("Administration", "Users", u.getId(), "Suppression du compte", u.getLogin());
                info("Compte supprimé", u.getPrenom() + " " + u.getNom());
                load();
            } else {
                error("Suppression impossible", "Ce compte est référencé (évaluations, journal, hiérarchie). Désactivez-le plutôt.");
            }
        } catch (Exception e) {
            error("Suppression impossible", "Ce compte est référencé ailleurs. Désactivez-le plutôt.");
        }
    }

    // Mot de passe

    public void preparerReset(Users u) {
        cible = u;
        nouveauMdp = genererMotDePasse();
        forcerChangement = true;
    }

    public void regenerer() { nouveauMdp = genererMotDePasse(); }

    public void reinitialiser() {
        authorization.requirePrivilege("USR_RESET");
        if (cible == null) return;
        if (nouveauMdp == null || nouveauMdp.length() < 8) { error("Mot de passe trop court", "8 caractères minimum."); return; }
        cible.setPassword(BCRYPT.hash(nouveauMdp));
        cible.setPassChange(forcerChangement ? 1 : 0);
        cible.setDateMaj(new Date());
        if (userDAO.merge(cible) == 1) {
            auditService.security("PASSWORD_RESET", "Réinitialisation du mot de passe", "Compte : " + cible.getLogin());
            cd.mura.hrx.utils.Dialogue.succes("Mot de passe réinitialisé", "Communiquez le mot de passe à " + cible.getPrenom() + " " + cible.getNom() + " par un canal sûr.");
            load();
        }
    }

    private static String genererMotDePasse() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) sb.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    // Helpers

    public String etatLdap(Users u) {
        try {
            LdapAccountStatusService.AccountStatus st = ldapAccountStatusService.check(u);
            return switch (st.state()) {
                case ACTIVE -> "Actif dans l'annuaire";
                case DISABLED -> "Désactivé dans l'annuaire";
                case NOT_FOUND -> "Absent de l'annuaire";
                default -> "";
            };
        } catch (Exception e) { return ""; }
    }

    private void info(String summary, String detail) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_INFO, summary, detail)); }
    private void error(String summary, String detail) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, summary, detail)); }

    @jakarta.inject.Inject private cd.mura.hrx.service.PhotoService photos;

    /** Retrait d'une photo inappropriée par l'administration. */
    public void retirerPhoto() {
        authorization.requirePrivilege("USR_EDIT");
        if (edit == null || edit.getId() == 0) return;
        photos.supprimer(edit.getId());
        edit.setAvatar(null);
        auditService.updated("Administration", "Users", edit.getId(), "Photo retirée par l'administration", edit.getNomComplet());
        FacesContext.getCurrentInstance().addMessage(null, new jakarta.faces.application.FacesMessage(jakarta.faces.application.FacesMessage.SEVERITY_INFO, "Photo retirée", edit.getNomComplet()));
    }
}
