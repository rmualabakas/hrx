package cd.mura.hrx.bean.eval;

import cd.mura.hrx.bean.config.LoginBean;
import cd.mura.hrx.bean.config.PrivilegeBean;
import cd.mura.hrx.dao.config.UserDAO;
import cd.mura.hrx.dao.eval.ObjectifDAO;
import cd.mura.hrx.dao.eval.NatureObjectifDAO;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.FicheObjectifs;
import cd.mura.hrx.entity.eval.NatureObjectif;
import cd.mura.hrx.entity.eval.Objectif;
import cd.mura.hrx.entity.eval.Periodicite;
import cd.mura.hrx.service.AuditService;
import jakarta.ejb.EJB;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;

import java.io.IOException;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.Year;
import java.util.*;

/**
 * Fiche de fixation des objectifs individuels (MAF 066) d'un salarié pour un exercice.
 * Le N+1 fixe et valide ; le salarié propose ; les deux signent.
 */
@Named
@ViewScoped
@Getter
@Setter
public class ObjectifsView implements Serializable {

    private static final long serialVersionUID = 1L;

    @Inject private LoginBean loginBean;
    @EJB private cd.mura.hrx.service.ConfidentialiteService confidentialite;
    @EJB private cd.mura.hrx.service.CongeService conges;
    @EJB private cd.mura.hrx.service.auth.DocumentAuthService sceaux;
    @Inject private PrivilegeBean privilegeBean;
    @Inject private AuditService auditService;
    @EJB private UserDAO userDAO;
    @EJB private ObjectifDAO objectifDAO;
    @EJB private cd.mura.hrx.dao.eval.EvaluationDAO evaluationDAO;
    /** Fiche d'évaluation de l'exercice qui fige les objectifs (null = aucune). */
    private cd.mura.hrx.entity.eval.Evaluation evaluationBloquante;
    @EJB private NatureObjectifDAO natureObjectifDAO;
    @EJB private cd.mura.hrx.dao.eval.ModeleFicheDAO modeleFicheDAO;
    @EJB private cd.mura.hrx.service.NotificationService notifications;
    @EJB private cd.mura.hrx.service.EvaluationService evaluationService;
    @Inject private cd.mura.hrx.service.FicheObjectifsExportService exportService;
    @Inject private cd.mura.hrx.service.recrutement.ClaudeCvService claude;
    @EJB private cd.mura.hrx.dao.config.AppDAO appDAO;

    /** Paramètres de vue. */
    private Integer salarieId;
    private Integer exercice;

    private Users salarie;
    private FicheObjectifs fiche;
    private List<Objectif> objectifs = new ArrayList<>();
    private List<Integer> exercices = new ArrayList<>();
    private List<NatureObjectif> natures = new ArrayList<>();
    private Integer editNatureId;
    private boolean moi, n1, hierarchie, dcht, interimN1;

    /** Objectif en édition dans le dialogue. */
    private Objectif edit = new Objectif();
    private String motifRefus;
    /** Motif pour lequel le collaborateur relève de la fiche Direction générale (MAF 158), null sinon ; "" = pas encore calculé. */
    private String motifDg = "";

    // chargement
    private boolean parametreInvalide;
    public String getSalarieParam() { return salarieId == null ? null : String.valueOf(salarieId); }
    public void setSalarieParam(String v) { Integer x = entier(v); if (v != null && !v.isBlank() && x == null) parametreInvalide = true; salarieId = x; }
    public String getExerciceParam() { return exercice == null ? null : String.valueOf(exercice); }
    public void setExerciceParam(String v) { Integer x = entier(v); if (v != null && !v.isBlank() && (x == null || x < 2000 || x > 2100)) { parametreInvalide = true; x = null; } exercice = x; }
    private static Integer entier(String v) { return v != null && v.trim().matches("\\d{1,9}") ? Integer.valueOf(v.trim()) : null; }

    public void charger() {
        Users courant = loginBean.getUsers();
        if (courant == null) return;
        if (parametreInvalide) { redirect("/ui/mesEvaluations"); return; }
        if (salarieId == null || salarieId <= 0) salarieId = courant.getId();
        if (exercice == null || exercice <= 0) exercice = Year.now().getValue();

        salarie = userDAO.findAccountById(salarieId);
        if (salarie == null) { redirect("/ui/equipe"); return; }

        moi = salarie.getId() == courant.getId();
        n1 = salarie.getSuperieurHierarchique() != null && salarie.getSuperieurHierarchique().getId() == courant.getId();
        // N+2, N+n ou responsable de l'entité du collaborateur (ou d'une entité parente) : même pouvoir que le N+1, et plus fort
        hierarchie = n1 || estDansMaLigne(salarie, courant.getId()) || (!moi && evaluationService.dirigeEntiteDe(salarie, courant.getId()));
        fiche = objectifDAO.findFiche(salarie.getId(), exercice);
        objectifs = fiche == null ? new ArrayList<>() : objectifDAO.objectifs(fiche.getId());
        // Intérim du N+1 en congé : droits de la hiérarchie, seulement tant que la fiche attend une action du N+1
        // (objectifs à fixer, revue ou signature en attente, contestation à traiter) ; une fiche signée lui reste fermée.
        boolean attendN1 = fiche == null || !fiche.isSignee() || objectifs.stream().anyMatch(Objectif::isContestationEnAttente);
        interimN1 = !moi && !n1 && !hierarchie && attendN1 && salarie.getSuperieurHierarchique() != null
                && conges.remplace(courant.getId(), salarie.getSuperieurHierarchique().getId())
                && !confidentialite.interdit(courant.getId(), salarie.getId());   // ni supérieur, ni collègue de même niveau
        hierarchie |= interimN1;
        dcht = (courant.getProfil() != null && courant.getProfil().getId() == 1) || privilegeBean.hasPrivilege("EVAL_DCHT");   // RH garant uniquement
        if (!moi && !hierarchie && !dcht) { redirect("/ui/home"); return; }
        // Sur sa propre fiche, chacun est un collaborateur : les droits RH ne permettent ni de fixer ni de valider ses propres objectifs.
        if (moi) { n1 = false; hierarchie = false; dcht = false; }
        natures = natureObjectifDAO.findPourExercice(exercice);
        // rubriques désactivées depuis mais encore portées par des objectifs existants : on les garde visibles
        for (Objectif o : objectifs) if (o.getNature() != null && natures.stream().noneMatch(n -> n.getId() == o.getNature().getId())) natures.add(o.getNature());
        // Une évaluation de l'exercice fige les objectifs : ils ont été recopiés dans la fiche d'évaluation.
        // Seule une évaluation de mi-parcours validée rouvre la possibilité d'une révision.
        evaluationBloquante = null;
        for (cd.mura.hrx.entity.eval.Evaluation ev : evaluationDAO.findBySalarie(salarie.getId())) {
            if (ev.getCampagne() == null || ev.getCampagne().getExercice() != exercice) continue;
            boolean revisionPermise = cd.mura.hrx.entity.eval.Campagne.MI_PARCOURS.equals(ev.getCampagne().getType()) && ev.isFinalisee();
            if (!revisionPermise) { evaluationBloquante = ev; break; }
        }
        if (moi) requalifierAutoValides(courant.getId());
        exercices = objectifDAO.exercices(salarie.getId());
        int annee = Year.now().getValue();
        for (int a : new int[]{annee + 1, annee}) if (!exercices.contains(a)) exercices.add(a);
        exercices.sort(Comparator.reverseOrder());
    }

    /**
     * Objectifs qu'un collaborateur ayant des droits RH avait saisis sur sa propre fiche et qui avaient été enregistrés comme fixés par
     * la hiérarchie : ils redeviennent ses propositions, à signer et à soumettre à son N+1. Sans effet dès que le N+1 est intervenu.
     */
    private void requalifierAutoValides(int moiId) {
        if (fiche == null || !ouverte() || fiche.isTransmise() || fiche.isSigneeN1() || fiche.isSigneeSalarie()) return;
        int n = 0;
        for (Objectif o : objectifs) {
            if (!isAutoValide(o, moiId)) continue;
            o.setOrigine(Objectif.ORIGINE_SALARIE); o.setStatut(Objectif.PROPOSE); o.setValidePar(null); o.setDateValidation(null);
            objectifDAO.save(o); n++;
        }
        if (n == 0) return;
        objectifs = objectifDAO.objectifs(fiche.getId());
        auditService.updated("Objectifs", "FicheObjectifs", fiche.getId(), "Objectifs saisis par le collaborateur remis en proposition",
                salarie.getNomComplet() + " : " + exercice + " (" + n + " objectif(s) à soumettre au N+1)");
    }
    static boolean isAutoValide(Objectif o, int moiId) {
        return o.isValide() && o.getCreePar() == moiId && o.getValidePar() != null && o.getValidePar() == moiId;
    }

    private boolean estDansMaLigne(Users u, int chefId) {
        Set<Integer> vus = new HashSet<>();
        Users cur = u.getSuperieurHierarchique();
        while (cur != null && vus.add(cur.getId())) {
            if (cur.getId() == chefId) return true;
            cur = userDAO.findAccountById(cur.getId()).getSuperieurHierarchique();
        }
        return false;
    }

    public void changerExercice() { fiche = null; charger(); }

    // droits
    /**
     * Circuit à double signature, sans aller-retour inutile : celui qui saisit ou modifie signe ce qu'il propose,
     * l'autre partie passe en revue et, s'il n'a rien à redire, signe à son tour : la fiche est alors définitive.
     * <ul>
     *   <li>Le N+1 saisit puis « signe et transmet » : le collaborateur signe (fiche définitive), demande une révision ou modifie.</li>
     *   <li>Le collaborateur propose ou modifie puis « signe et soumet » : le N+1 voit les modifications, valide et signe en une fois.</li>
     *   <li>Toute modification d'une partie annule la signature de l'autre, qui doit revoir la fiche.</li>
     * </ul>
     */
    public boolean isFigee() { return fiche != null && fiche.isSignee(); }
    private boolean pilote() { return (n1 || hierarchie || dcht) && !moi; }

    @jakarta.ejb.EJB private cd.mura.hrx.service.AlertesService alertes;
    @jakarta.ejb.EJB private cd.mura.hrx.service.EquipeService equipeService;
    /** Échéance en cours du circuit (48 h ouvrées) : signature du collaborateur ou réponse du N+1 à une révision. */
    public LocalDate getEcheanceCircuit() {
        if (fiche == null) return null;
        FicheObjectifs f = objectifDAO.findFiche(fiche.getId());
        LocalDate r = alertes.echeanceRevision(f);
        return r != null ? r : alertes.echeanceSignature(f);
    }
    public boolean isEcheanceDepassee() { LocalDate e = getEcheanceCircuit(); return e != null && LocalDate.now().isAfter(e); }
    public String getEcheanceTexte() {
        LocalDate e = getEcheanceCircuit();
        if (e == null) return "";
        String d = e.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRENCH));
        long j = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), e);
        return j < 0 ? "délai dépassé, à traiter dès que possible" : j == 0 ? "échéance aujourd'hui (" + d + ")" : j == 1 ? "échéance demain (" + d + ")" : "à faire avant le " + d;
    }
    /** Objectifs modifiés par le collaborateur, en attente de la revue du N+1. */
    public long getNbModifies() { return objectifs.stream().filter(o -> o.isPropose() && o.isModifie()).count(); }
    /** Le N+1 signe et transmet : rien n'est encore signé, aucune révision en attente. */
    public boolean isPeutTransmettre() {
        return pilote() && fiche != null && !fiche.isSignee() && !fiche.isSigneeN1() && !fiche.isSigneeSalarie() && getNbContestations() == 0 && !isVerrouEvaluation();
    }
    /** Le collaborateur signe : fiche que son N+1 lui a transmise, ou ses propres propositions et modifications à soumettre. */
    public boolean isPeutSignerSalarie() {
        if (!moi || fiche == null || fiche.isSignee() || fiche.isSigneeSalarie() || getNbContestations() > 0 || isVerrouEvaluation()) return false;
        if (getNbValides() + getNbProposes() == 0) return false;
        return fiche.isSigneeN1() || fiche.isTransmise() || getNbProposes() > 0;
    }
    /** Le N+1 passe en revue ce que le collaborateur a signé : il valide et signe en une seule fois. */
    public boolean isPeutSignerN1() { return pilote() && fiche != null && fiche.isSigneeSalarie() && !fiche.isSigneeN1() && !fiche.isSignee() && getNbContestations() == 0 && !isVerrouEvaluation(); }
    /** Étape du circuit, pour l'affichage. */
    public String getEtapeCircuit() {
        if (fiche == null) return "saisie";
        if (fiche.isSignee()) return "signee";
        if (getNbContestations() > 0) return "revision";
        if (fiche.isSigneeSalarie()) return "n1";
        if (fiche.isSigneeN1()) return "collaborateur";
        return "saisie";
    }
    /** Libellé de l'étape de revue (2e étape du circuit). */
    public String getEtapeRevueLibelle() {
        return switch (getEtapeCircuit()) {
            case "revision" -> "Révision demandée";
            case "n1" -> "Revue par le N+1";
            case "collaborateur" -> "Chez le collaborateur";
            default -> "Revue par l'autre partie";
        };
    }
    /** Le N+1 (ou la hiérarchie) modifie la fiche : sa propre signature et celle du collaborateur tombent. */
    private void annulerTransmissionSiModifiee() {
        if (fiche == null || !pilote()) return;
        boolean avaitN1 = fiche.isSigneeN1(), avaitSal = fiche.isSigneeSalarie();
        if (!avaitN1 && !avaitSal) return;
        fiche.setDateSignatureN1(null); fiche.setSignataireN1(null); fiche.setDateSignatureSalarie(null);
        fiche = objectifDAO.saveFiche(fiche);
        FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_WARN, "Fiche à signer de nouveau",
                avaitSal ? "Vous avez modifié une fiche déjà signée par le collaborateur : signez-la et transmettez-la de nouveau, il devra la signer à son tour."
                         : "Vous avez modifié une fiche déjà transmise : signez-la et transmettez-la de nouveau une fois vos corrections terminées."));
    }
    /** Le collaborateur modifie la fiche : sa signature et celle du N+1 tombent ; il soumettra de nouveau en signant. */
    private void annulerSignaturesSiModifieeParSalarie() {
        if (fiche == null || !moi) return;
        if (!fiche.isSigneeN1() && !fiche.isSigneeSalarie()) return;
        boolean avaitN1 = fiche.isSigneeN1();
        fiche.setDateSignatureN1(null); fiche.setSignataireN1(null); fiche.setDateSignatureSalarie(null);
        fiche = objectifDAO.saveFiche(fiche);
        if (avaitN1) FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_WARN, "Modification à faire valider",
                "Votre N+1 avait signé la fiche : votre modification annule sa signature. Signez la fiche pour la lui soumettre, il validera vos modifications."));
    }

    /** Le N+1 signe la fiche et la transmet au collaborateur, qui n'aura plus qu'à signer s'il est d'accord. */
    public void transmettre() {
        if (!isPeutTransmettre()) return;
        if (getNbValides() == 0) { cd.mura.hrx.utils.Dialogue.erreur("Aucun objectif validé", "Saisissez au moins un objectif avant de transmettre la fiche."); return; }
        if (getNbProposes() > 0) { cd.mura.hrx.utils.Dialogue.erreur("Propositions en attente", "Validez ou refusez d'abord les objectifs proposés par le collaborateur."); return; }
        if (!isPonderationLibre() && getPoidsTotal() != 100) { cd.mura.hrx.utils.Dialogue.erreur("Pondération incomplète", "La somme des pondérations doit faire 100 %. Laissez-les toutes à 0 pour donner la même pondération à chaque objectif."); return; }
        Date now = new Date();
        fiche.setDateTransmission(now);
        fiche.setDateSignatureN1(now);
        fiche.setSignataireN1(loginBean.getUsers());
        fiche = objectifDAO.saveFiche(fiche);
        auditService.updated("Objectifs", "FicheObjectifs", fiche.getId(), "Fiche d'objectifs signée par le N+1 et transmise au collaborateur", salarie.getNomComplet() + " : " + exercice + " (" + getNbValides() + " objectifs)");
        try { notifications.ficheObjectifsTransmise(objectifDAO.findFiche(fiche.getId())); } catch (Exception ex) { }
        cd.mura.hrx.utils.Dialogue.succes("Fiche signée et transmise", salarie.getNomComplet() + " est prévenu par e-mail. S'il signe, la fiche est définitive ; s'il modifie un objectif ou demande une révision, vous passerez ses changements en revue.");
    }
    /** Une fiche d'évaluation de l'exercice existe : les objectifs ne peuvent plus bouger, même après réouverture. */
    public boolean isVerrouEvaluation() { return evaluationBloquante != null; }
    public String getMotifVerrou() {
        if (evaluationBloquante == null) return "";
        return "Ces objectifs sont repris dans la fiche d'évaluation « " + evaluationBloquante.getCampagne().getLibelle() + " » ("
                + evaluationBloquante.getStatutLabel().toLowerCase(java.util.Locale.ROOT) + "). Ils ne sont plus modifiables pour l'exercice " + exercice + ".";
    }
    private boolean ouverte() { return !isFigee() && !isVerrouEvaluation(); }
    /** Le N+1 (ou la DCHT) pilote la fiche : fixe, valide, refuse, signe côté N+1. */
    public boolean isPeutFixer() { return (n1 || hierarchie || dcht) && ouverte(); }
    /** Le salarié propose des objectifs tant que la fiche n'est ni signée ni reprise dans une évaluation. */
    public boolean isPeutProposer() { return moi && ouverte(); }
    public boolean isPeutModifier(Objectif o) {
        if (!ouverte()) return false;
        if (n1 || hierarchie || dcht) return true;
        // le salarié retouche ses propositions, et les objectifs fixés par sa hiérarchie une fois la fiche transmise :
        // sa modification est alors soumise au N+1, qui voit l'avant / après
        if (!moi || o.isContestationEnAttente()) return false;
        if (o.isPropose()) return o.isParSalarie() || o.isModifie();
        return o.isValide() && fiche != null && fiche.isTransmise();
    }
    public boolean isPeutSupprimer(Objectif o) {
        if (!ouverte()) return false;
        if (n1 || hierarchie || dcht) return true;
        return moi && o.isParSalarie() && o.isPropose();
    }
    /** De retour d'absence : nom de l'intérim qui a signé cette fiche à ma place (N+1), si je peux la rouvrir ; sinon null. */
    public String getSigneeParMonInterim() {
        if (fiche == null || !n1 || moi || fiche.getSignataireN1() == null || fiche.getDateSignatureN1() == null) return null;
        Users me = loginBean.getUsers();
        if (fiche.getSignataireN1().getId() == me.getId()) return null;
        try {
            return conges.aRemplace(fiche.getSignataireN1().getId(), me.getId(), fiche.getDateSignatureN1()) ? fiche.getSignataireN1().getNomComplet() : null;
        } catch (Exception ex) { return null; }
    }
    public boolean isPeutRouvrir() { return isFigee() && !isVerrouEvaluation() && (n1 || hierarchie || dcht) && !moi; }
    /** Supérieur au-dessus du N+1 (ou responsable de l'entité) qui valide et signe à sa place. */
    public boolean isALaPlaceDuN1() { return hierarchie && !n1 && !moi && !interimN1; }
    public boolean isLectureSeule() { return !isPeutFixer() && !isPeutProposer(); }

    // lecture
    public List<String> getGroupes() {
        List<String> g = new ArrayList<>();
        for (NatureObjectif n : natures) if (!g.contains(n.getGroupe())) g.add(n.getGroupe());
        return g;
    }
    public List<NatureObjectif> naturesDu(String groupe) { return natures.stream().filter(n -> n.getGroupe().equals(groupe)).toList(); }
    public Periodicite[] getPeriodicites() { return Periodicite.values(); }
    public List<Objectif> objectifsDe(NatureObjectif n) { return objectifs.stream().filter(o -> o.getNature() != null && o.getNature().getId() == n.getId()).toList(); }
    public boolean groupeVide(String groupe) { return naturesDu(groupe).stream().allMatch(n -> objectifsDe(n).isEmpty()); }
    public long getNbValides() { return objectifs.stream().filter(Objectif::isValide).count(); }
    public long getNbProposes() { return objectifs.stream().filter(Objectif::isPropose).count(); }
    public int getPoidsTotal() { return objectifs.stream().filter(Objectif::isValide).mapToInt(Objectif::getPoids).sum(); }
    public boolean isPonderationLibre() { return objectifs.stream().filter(Objectif::isValide).allMatch(o -> o.getPoids() == 0); }

    public String getAnciennete() {
        if (salarie == null || salarie.getDateEmbauche() == null) return "—";
        LocalDate d = salarie.getDateEmbauche().toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        Period p = Period.between(d, LocalDate.now());
        String a = p.getYears() > 0 ? p.getYears() + " an" + (p.getYears() > 1 ? "s" : "") : "";
        String m = p.getMonths() > 0 ? p.getMonths() + " mois" : "";
        return (a + (a.isEmpty() || m.isEmpty() ? "" : " et ") + m).isEmpty() ? "moins d'un mois" : a + (a.isEmpty() || m.isEmpty() ? "" : " et ") + m;
    }

    /** Contexte de fixation affiché en tête de fiche, même avant la création de la fiche. */
    public boolean isRecrueExercice() {
        if (salarie == null || salarie.getDateEmbauche() == null || exercice == null) return false;
        return salarie.getDateEmbauche().toInstant().atZone(ZoneId.systemDefault()).toLocalDate().getYear() == exercice;
    }
    public String getContexteFixation() {
        if (fiche != null) return fiche.getMotifLabel();
        return isRecrueExercice() ? "Fixation à la prise de poste" : "Fixation en début d'exercice";
    }
    public LocalDate getDateEffet() {
        if (fiche != null && fiche.getDateEffet() != null) return fiche.getDateEffet();
        if (isRecrueExercice()) return salarie.getDateEmbauche().toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return exercice == null ? null : LocalDate.of(exercice, 1, 1);
    }
    // Grille MAF 158 (collaborateurs rattachés à la Direction générale)
    public String getMotifDg() {
        if ("".equals(motifDg)) motifDg = salarie == null ? null : modeleFicheDAO.motifFicheDg(salarie);
        return motifDg;
    }
    public boolean isGrilleDgAppliquee() {
        java.util.Set<String> libs = new java.util.HashSet<>(); for (Objectif o : objectifs) libs.add(s(o.getLibelle()).trim());
        return cd.mura.hrx.entity.eval.GrilleDirectionGenerale.CRITERES.stream().filter(c -> libs.contains(c.libelle())).count() >= 3;
    }
    public boolean isPeutPreRemplirDg() { return isPeutFixer() && getMotifDg() != null && !isGrilleDgAppliquee(); }

    /** Ajoute les critères MAF 158 comme objectifs fixés par le N+1, avec leurs pondérations (total 100 %), à retirer ou ajuster ensuite. */
    public void preRemplirDg() {
        if (!isPeutPreRemplirDg()) return;
        FicheObjectifs f = ficheOuCreer();
        java.util.Map<String, NatureObjectif> parCode = new java.util.HashMap<>();
        for (NatureObjectif n : natures) parCode.put(n.getCode(), n);
        if (natures.isEmpty()) { error("Aucune rubrique", "Aucune rubrique d'objectifs n'est définie pour l'exercice " + exercice + "."); return; }
        int ordre = objectifs.size(), t0 = getTrimestreDebut(), n = 0;
        for (cd.mura.hrx.entity.eval.GrilleDirectionGenerale.Critere c : cd.mura.hrx.entity.eval.GrilleDirectionGenerale.CRITERES) {
            Objectif o = new Objectif();
            o.setFiche(objectifDAO.refFiche(f.getId()));
            o.setNature(parCode.getOrDefault(c.natureCode(), natures.get(0)));
            o.setActivite(c.activite()); o.setLibelle(c.libelle()); o.setIndicateur(c.indicateur()); o.setCible("100 %");
            o.setT1(t0 <= 1); o.setT2(t0 <= 2); o.setT3(t0 <= 3); o.setT4(true);
            o.setPoids(c.poids()); o.setOrdre(++ordre);
            o.setOrigine(Objectif.ORIGINE_N1); o.setStatut(Objectif.VALIDE);
            o.setCreePar(loginBean.getUsers().getId()); o.setValidePar(loginBean.getUsers().getId()); o.setDateValidation(new Date());
            objectifDAO.save(o); n++;
        }
        auditService.created("Objectifs", "FicheObjectifs", f.getId(), "Grille Direction générale (MAF 158) appliquée", salarie.getNomComplet() + " : " + n + " critères");
        charger();
        info("Grille MAF 158 appliquée", n + " critères ajoutés avec leurs pondérations. Retirez ceux qui ne s'appliquent pas (« si manager », « si ordonnateur »…) et répartissez leur poids pour garder un total de 100 %.");
    }

    public int getTrimestreDebut() { LocalDate d = getDateEffet(); return d == null ? 1 : (d.getMonthValue() - 1) / 3 + 1; }
    /** La fiche de l'exercice est en retard si l'on a dépassé la fenêtre de fixation (fin janvier, ou 1 mois après l'embauche). */
    public boolean isFixationEnRetard() {
        if (fiche != null && fiche.isSignee()) return false;
        LocalDate d = getDateEffet();
        return d != null && LocalDate.now().isAfter(d.plusMonths(1));
    }

    public String initiales() {
        if (salarie == null) return "";
        String p = s(salarie.getPrenom()), n = s(salarie.getNom());
        return ((p.isEmpty() ? "" : p.substring(0, 1)) + (n.isEmpty() ? "" : n.substring(0, 1))).toUpperCase(Locale.ROOT);
    }

    // fiche
    private FicheObjectifs ficheOuCreer() {
        if (fiche == null) {
            fiche = objectifDAO.creerFiche(salarie, exercice, salarie.getSuperieurHierarchique(), null);
            auditService.created("Objectifs", "FicheObjectifs", fiche.getId(), "Ouverture de la fiche de fixation", salarie.getNomComplet() + " : " + exercice);
        }
        return fiche;
    }

    public void enregistrerMission() {
        if (!isPeutFixer()) return;
        ficheOuCreer();
        fiche = objectifDAO.saveFiche(fiche);
        info("Mission enregistrée", "");
    }

    public void signer() {
        if (fiche == null) { error("Fiche vide", "Ajoutez au moins un objectif avant de signer."); return; }
        if (getNbContestations() > 0) { cd.mura.hrx.utils.Dialogue.erreur("Révision demandée", pilote()
                ? "Le collaborateur demande la révision de " + getNbContestations() + " objectif(s) : révisez-les ou maintenez-les en motivant votre réponse avant de signer."
                : "Votre N+1 doit d'abord répondre à votre demande de révision avant que la fiche puisse être signée."); return; }
        Date now = new Date();
        if (moi) {
            if (!isPeutSignerSalarie()) { cd.mura.hrx.utils.Dialogue.erreur("Signature impossible",
                    fiche.isSigneeSalarie() ? "Vous avez déjà signé cette fiche : votre N+1 la passe en revue."
                    : "Votre N+1 prépare vos objectifs. Vous pourrez signer dès qu'il vous aura transmis la fiche, ou proposer vous-même des objectifs puis signer pour les lui soumettre."); return; }
            long aRevoir = getNbProposes();
            fiche.setDateSignatureSalarie(now);
            if (fiche.isSigneeN1() && aRevoir == 0) fiche.setStatut(FicheObjectifs.SIGNEE);
            fiche = objectifDAO.saveFiche(fiche);
            auditService.updated("Objectifs", "FicheObjectifs", fiche.getId(), fiche.isSignee() ? "Fiche d'objectifs signée par les deux parties" : "Fiche d'objectifs signée et soumise par le collaborateur",
                    salarie.getNomComplet() + " : " + exercice + (aRevoir > 0 ? " (" + aRevoir + " proposition(s) ou modification(s) à valider)" : ""));
            if (fiche.isSignee()) apresSignatureComplete();
            else {
                try { notifications.ficheObjectifsSoumise(objectifDAO.findFiche(fiche.getId()), aRevoir); } catch (Exception ex) { }
                cd.mura.hrx.utils.Dialogue.succes("Fiche signée et soumise", (salarie.getSuperieurHierarchique() == null
                        ? "Aucun N+1 n'est enregistré sur votre compte : demandez à la DCHT de le renseigner pour que votre fiche soit revue. " : "Votre N+1 est prévenu par e-mail. ")
                        + (aRevoir > 0 ? "Il verra vos propositions et modifications ; s'il les accepte, il signe et la fiche est définitive." : "Dès qu'il aura signé, la fiche sera définitive."));
            }
        } else if (pilote()) {
            if (!fiche.isSigneeSalarie()) { transmettre(); return; }
            if (!isPeutSignerN1()) return;
            // valider et signer en une seule fois : les propositions et modifications du collaborateur sont acceptées
            int acceptees = 0;
            for (Objectif o : objectifs) {
                if (!o.isPropose()) continue;
                Objectif x = objectifDAO.find(o.getId());
                x.setStatut(Objectif.VALIDE); x.setValidePar(loginBean.getUsers().getId()); x.setDateValidation(now); x.setMotifRefus(null); x.setVersionPrecedente(null);
                objectifDAO.save(x); acceptees++;
            }
            objectifs = objectifDAO.objectifs(fiche.getId());
            if (getNbValides() == 0) { error("Aucun objectif", "La fiche doit contenir au moins un objectif."); return; }
            if (!isPonderationLibre() && getPoidsTotal() != 100) { cd.mura.hrx.utils.Dialogue.erreur("Pondération incomplète", "Les propositions sont validées, mais la somme des pondérations doit faire 100 % pour signer. Corrigez-les : le collaborateur devra alors signer de nouveau."); charger(); return; }
            fiche.setDateSignatureN1(now); fiche.setSignataireN1(loginBean.getUsers());
            if (fiche.getDateTransmission() == null) fiche.setDateTransmission(now);
            fiche.setStatut(FicheObjectifs.SIGNEE);
            fiche = objectifDAO.saveFiche(fiche);
            auditService.updated("Objectifs", "FicheObjectifs", fiche.getId(), "Fiche d'objectifs validée et signée par le N+1",
                    salarie.getNomComplet() + " : " + exercice + (acceptees > 0 ? " (" + acceptees + " proposition(s) ou modification(s) du collaborateur acceptée(s))" : ""));
            apresSignatureComplete();
        }
        charger();
    }

    /** Fiche signée par les deux parties : notification, puis intégration automatique à la campagne ouverte si le collaborateur est éligible. */
    private void apresSignatureComplete() {
        try { notifications.ficheObjectifsSignee(objectifDAO.findFiche(fiche.getId())); } catch (Exception ex) { }
        String integration = null;
        try { integration = equipeService.integrerSiEligible(salarie.getId()); } catch (Exception ex) { }
        cd.mura.hrx.utils.Dialogue.succes("Fiche signée par les deux parties", "Les objectifs sont figés pour l'exercice " + exercice + "."
                + (integration == null ? "" : " " + integration));
    }

    /** Le collaborateur annule sa modification d'un objectif fixé par son N+1 : la version d'origine revient. */
    public boolean isPeutAnnulerModification(Objectif o) { return moi && ouverte() && o.isPropose() && o.isModifie(); }
    public void annulerModification(Objectif o) {
        Objectif x = objectifDAO.find(o.getId());
        if (x == null || !isPeutAnnulerModification(x)) return;
        x.restaurerVersion(natureObjectifDAO::find);
        x.setStatut(Objectif.VALIDE);
        objectifDAO.save(x);
        auditService.updated("Objectifs", "Objectif", x.getId(), "Modification d'objectif annulée par le collaborateur", salarie.getNomComplet() + " : " + x.getLibelle());
        info("Modification annulée", x.getLibelle());
        charger();
    }

    public void rouvrir() {
        if (fiche == null || !(n1 || hierarchie || dcht)) return;
        if (isVerrouEvaluation()) { error("Réouverture impossible", getMotifVerrou()); return; }
        fiche.setStatut(FicheObjectifs.EN_COURS);
        fiche.setDateSignatureSalarie(null);
        fiche.setDateSignatureN1(null);
        fiche.setSignataireN1(null);
        fiche.setDateTransmission(null);
        fiche = objectifDAO.saveFiche(fiche);
        auditService.updated("Objectifs", "FicheObjectifs", fiche.getId(), "Réouverture de la fiche d'objectifs", salarie.getNomComplet() + " : " + exercice);
        cd.mura.hrx.utils.Dialogue.succes("Fiche rouverte", "Les signatures sont annulées. Corrigez les objectifs puis transmettez de nouveau la fiche au collaborateur, qui la signera avant vous.");
    }

    // objectifs
    public void nouveau(Integer natureId) {
        edit = new Objectif();
        editNatureId = natureId != null ? natureId : (natures.isEmpty() ? null : natures.get(0).getId());
        edit.setOrdre(objectifs.size() + 1);
        edit.setCible("100 %");
        int t0 = getTrimestreDebut();
        edit.setT1(t0 <= 1); edit.setT2(t0 <= 2); edit.setT3(t0 <= 3);
        if (moi && !n1 && !dcht) { edit.setOrigine(Objectif.ORIGINE_SALARIE); edit.setStatut(Objectif.PROPOSE); }
    }

    public void modifier(Objectif o) {
        edit = objectifDAO.find(o.getId()); if (edit == null) edit = o;
        editNatureId = edit.getNature() == null ? null : edit.getNature().getId();
        if (moi && !isPeutFixer() && edit.isValide()) edit.memoriserVersion();   // le N+1 verra ce que le collaborateur a changé
    }

    public void enregistrer() {
        if (edit.getLibelle() == null || edit.getLibelle().isBlank()) { error("Objectif incomplet", "Formulez l'objectif."); return; }
        NatureObjectif nat = editNatureId == null ? null : natureObjectifDAO.find(editNatureId);
        if (nat == null) { error("Rubrique manquante", "Choisissez la rubrique de l'objectif."); return; }
        edit.setNature(nat);
        if (!edit.isT1() && !edit.isT2() && !edit.isT3() && !edit.isT4()) { error("Période manquante", "Cochez au moins un trimestre d'atteinte."); return; }
        boolean creation = edit.getId() == 0;
        String cle = cleDoublon(edit);
        if (objectifs.stream().anyMatch(x -> x.getId() != edit.getId() && cleDoublon(x).equals(cle))) {
            error("Objectif déjà présent", "Un objectif identique figure déjà dans cette rubrique de la fiche."); return;
        }
        if (creation) {
            if (!isPeutFixer() && !isPeutProposer()) return;
            edit.setFiche(objectifDAO.refFiche(ficheOuCreer().getId()));
            edit.setCreePar(loginBean.getUsers().getId());
            if (isPeutFixer()) { edit.setOrigine(Objectif.ORIGINE_N1); edit.setStatut(Objectif.VALIDE); edit.setValidePar(loginBean.getUsers().getId()); edit.setDateValidation(new Date()); }
            else { edit.setOrigine(Objectif.ORIGINE_SALARIE); edit.setStatut(Objectif.PROPOSE); }
        } else if (!isPeutModifier(edit)) { error("Modification refusée", "Cet objectif ne peut plus être modifié."); return; }
        else if (!isPeutFixer()) {
            // mise à jour par le salarié lui-même : l'objectif redevient une proposition soumise à la hiérarchie
            edit.setStatut(Objectif.PROPOSE); edit.setValidePar(null); edit.setDateValidation(null); edit.setMotifRefus(null);
            if (edit.isModifie() && edit.getModifications().isEmpty()) {   // rien n'a changé : l'objectif reste tel que fixé
                edit.setVersionPrecedente(null); edit.setStatut(Objectif.VALIDE);
                info("Aucune modification", "L'objectif est inchangé."); charger(); return;
            }
        }
        edit.setLibelle(edit.getLibelle().trim());
        boolean revision = !creation && isPeutFixer() && edit.isContestationEnAttente();
        if (revision) {
            edit.setContestationStatut(Objectif.CONTEST_REVISE); edit.setDateReponseContestation(new Date());
            edit.setContestationReponse(reponseContestation == null || reponseContestation.isBlank() ? "Objectif révisé suite à votre demande." : reponseContestation.trim());
            reponseContestation = null;
        }
        objectifDAO.save(edit);
        if (!revision && isPeutFixer()) annulerTransmissionSiModifiee();
        if (!isPeutFixer()) annulerSignaturesSiModifieeParSalarie();
        if (revision) {
            auditService.updated("Objectifs", "Objectif", edit.getId(), "Objectif révisé à la demande du collaborateur", salarie.getNomComplet() + " : " + edit.getLibelle());
            try { notifications.contestationTraitee(objectifDAO.findFiche(fiche.getId()), edit); } catch (Exception ex) { }
        }
        auditService.log(creation ? "CREATE" : "UPDATE", "Objectifs", "Objectif", edit.getId(),
                creation ? (edit.isPropose() ? "Proposition d'objectif" : "Fixation d'un objectif") : "Modification d'un objectif",
                salarie.getNomComplet() + " : " + nat.getLibelle() + " : " + edit.getLibelle(), true);
        info(creation ? (edit.isPropose() ? "Proposition enregistrée" : "Objectif fixé") : (edit.isPropose() && !isPeutFixer() ? "Modification enregistrée" : "Objectif mis à jour"),
                edit.isPropose() && !isPeutFixer() ? "Quand vous avez terminé, signez la fiche pour soumettre vos propositions et modifications à votre N+1." : edit.getLibelle());
        charger();
    }

    public void valider(Objectif o) {
        if (!isPeutFixer()) return;
        Objectif x = objectifDAO.find(o.getId());
        boolean revision = accepter(x);
        if (revision) { try { notifications.contestationTraitee(objectifDAO.findFiche(fiche.getId()), x); } catch (Exception ex) { } }
        auditService.updated("Objectifs", "Objectif", x.getId(), "Validation d'un objectif proposé", salarie.getNomComplet() + " : " + x.getLibelle());
        try { notifications.objectifTraite(objectifDAO.findFiche(fiche.getId()), x, true); } catch (Exception ex) { }
        info("Objectif validé", x.getLibelle());
        charger();
    }

    public void preparerRefus(Objectif o) { edit = o; motifRefus = null; }

    public void refuser() {
        if (!isPeutFixer() || edit == null) return;
        Objectif x = objectifDAO.find(edit.getId());
        boolean modification = rejeter(x);
        annulerTransmissionSiModifiee();
        auditService.updated("Objectifs", "Objectif", x.getId(), "Refus d'un objectif proposé", salarie.getNomComplet() + " : " + x.getLibelle());
        try { notifications.objectifTraite(objectifDAO.findFiche(fiche.getId()), x, false); } catch (Exception ex) { }
        info(modification ? "Modification refusée : version d'origine rétablie" : "Proposition refusée", x.getLibelle());
        charger();
    }

    /** @return true si l'objectif faisait l'objet d'une demande de révision, close par cette acceptation */
    private boolean accepter(Objectif x) {
        x.setStatut(Objectif.VALIDE); x.setValidePar(loginBean.getUsers().getId()); x.setDateValidation(new Date()); x.setMotifRefus(null); x.setVersionPrecedente(null);
        boolean revision = x.isContestationEnAttente();
        if (revision) { x.setContestationStatut(Objectif.CONTEST_REVISE); x.setDateReponseContestation(new Date()); x.setContestationReponse("Proposition du collaborateur acceptée."); }
        objectifDAO.save(x);
        return revision;
    }
    /** @return true s'il s'agissait d'une modification : l'objectif revient alors à sa version d'origine */
    private boolean rejeter(Objectif x) {
        boolean modification = x.isModifie();
        if (modification) {
            x.restaurerVersion(natureObjectifDAO::find);
            x.setStatut(Objectif.VALIDE); x.setMotifRefus(motifRefus);
        } else { x.setStatut(Objectif.REFUSE); x.setMotifRefus(motifRefus); }
        x.setValidePar(loginBean.getUsers().getId()); x.setDateValidation(new Date());
        objectifDAO.save(x);
        return modification;
    }

    // ------------------------------------------------------------------ validation ou refus de plusieurs propositions à la fois

    /** Identifiants cochés, séparés par des virgules. */
    private String lotIds;
    private boolean lotRefus, lotLu;
    private List<Objectif> lot = new ArrayList<>();

    /** Barre de sélection : dès deux propositions à traiter. */
    public boolean isPeutTraiterLot() { return isPeutFixer() && getNbProposes() > 1; }

    /** Propositions cochées, relues dans la fiche : un identifiant étranger à la fiche ou déjà traité est ignoré. */
    static List<Objectif> selection(List<Objectif> objectifs, String ids) {
        Set<String> choisis = ids == null ? Set.of() : new HashSet<>(Arrays.asList(ids.trim().split("\\s*,\\s*")));
        return objectifs.stream().filter(Objectif::isPropose).filter(o -> choisis.contains(String.valueOf(o.getId()))).toList();
    }

    public void preparerLot(boolean refus) {
        if (!isPeutFixer()) return;
        objectifs = objectifDAO.objectifs(fiche.getId());
        lot = selection(objectifs, lotIds);
        lotRefus = refus; lotLu = false; motifRefus = null;
        if (lot.isEmpty()) { cd.mura.hrx.utils.Dialogue.alerte("Aucune proposition sélectionnée", "Cochez les objectifs à traiter, ou cliquez sur « Tout sélectionner »."); return; }
        org.primefaces.PrimeFaces.current().ajax().addCallbackParam("ok", true);
    }

    public void traiterLot() {
        if (!isPeutFixer() || lot.isEmpty()) return;
        if (lotRefus && (motifRefus == null || motifRefus.isBlank())) { error("Motif requis", "Indiquez le motif du refus : il est communiqué au collaborateur."); return; }
        if (!lotRefus && !lotLu) { error("Lecture à confirmer", "Confirmez que vous avez lu les objectifs avant de les valider."); return; }
        List<Objectif> traites = new ArrayList<>();
        for (Objectif o : lot) {
            Objectif x = objectifDAO.find(o.getId());
            if (x == null || !x.isPropose()) continue;   // traité entre-temps
            if (lotRefus) rejeter(x); else accepter(x);
            traites.add(x);
        }
        if (traites.isEmpty()) { lot = new ArrayList<>(); lotIds = null; charger(); error("Aucun objectif traité", "Ces propositions ont déjà été traitées."); return; }
        if (lotRefus) annulerTransmissionSiModifiee();
        int n = traites.size();
        auditService.updated("Objectifs", "FicheObjectifs", fiche.getId(), (lotRefus ? "Refus" : "Validation") + " de " + n + " objectif(s) proposés en une fois",
                salarie.getNomComplet() + " : " + exercice + (lotRefus ? "\nMotif : " + motifRefus : "\nLecture des objectifs confirmée") + "\n- " + String.join("\n- ", traites.stream().map(Objectif::getLibelle).toList()));
        try { notifications.objectifsTraites(objectifDAO.findFiche(fiche.getId()), traites, !lotRefus, motifRefus); } catch (Exception ex) { }
        lot = new ArrayList<>(); lotIds = null; lotLu = false;
        org.primefaces.PrimeFaces.current().ajax().addCallbackParam("ok", true);
        charger();
        long reste = getNbProposes();
        info(n + " objectif" + (n > 1 ? "s" : "") + (lotRefus ? " refusé" : " validé") + (n > 1 ? "s" : ""), reste == 0 ? "Plus aucune proposition en attente." : reste + " proposition(s) encore à traiter.");
    }

    // contestation d'un objectif par le collaborateur
    private String motifContestation, commentaireContestation, reponseContestation;
    public String getMotifContestation() { return motifContestation; }
    public void setMotifContestation(String v) { motifContestation = v; }
    public String getCommentaireContestation() { return commentaireContestation; }
    public void setCommentaireContestation(String v) { commentaireContestation = v; }
    public String getReponseContestation() { return reponseContestation; }
    public void setReponseContestation(String v) { reponseContestation = v; }
    public java.util.Map<String, String> getMotifsContestation() { return Objectif.MOTIFS_CONTESTATION; }
    public long getNbContestations() { return objectifs.stream().filter(Objectif::isContestationEnAttente).count(); }
    /** Colonne d'actions affichée : édition possible, ou demande / traitement d'une révision. */
    public boolean isAvecActions() { return !isLectureSeule() || objectifs.stream().anyMatch(o -> isPeutContester(o) || isPeutRetirerContestation(o) || isPeutTraiterContestation(o) || isPeutRetirerDoublon(o)); }

    // doublons

    /** Clé de comparaison : même rubrique et même libellé (casse, accents et espaces ignorés). */
    static String cleDoublon(Objectif o) {
        String l = o.getLibelle() == null ? "" : java.text.Normalizer.normalize(o.getLibelle(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("\\s+", " ").trim().toLowerCase(java.util.Locale.ROOT);
        return (o.getNature() == null ? 0 : o.getNature().getId()) + "|" + l;
    }
    /** Objectif identique à un autre saisi avant lui sur la même fiche : c'est la copie en trop. */
    public boolean isDoublon(Objectif o) {
        String k = cleDoublon(o);
        return objectifs.stream().anyMatch(x -> x.getId() != o.getId() && x.getId() < o.getId() && cleDoublon(x).equals(k));
    }
    /**
     * Fiche signée ou reprise dans une évaluation non validée : le N+1, sa hiérarchie ou la DCHT peut encore retirer une copie
     * en double (l'original reste, la ligne disparaît aussi de la fiche d'évaluation).
     */
    public boolean isPeutRetirerDoublon(Objectif o) {
        if (moi || !(n1 || hierarchie || dcht) || isPeutSupprimer(o) || !isDoublon(o)) return false;
        return evaluationBloquante == null || !evaluationBloquante.isFinalisee();
    }
    public void retirerDoublon(Objectif o) {
        if (!isPeutRetirerDoublon(o)) { error("Retrait refusé", "Seule une copie en double d'un objectif peut être retirée, tant que l'évaluation n'est pas validée."); return; }
        try { evaluationService.retirerObjectifDoublon(o.getId()); }
        catch (Exception ex) { Throwable c = ex; while (c.getCause() != null) c = c.getCause(); error("Retrait impossible", c.getMessage()); return; }
        auditService.deleted("Objectifs", "Objectif", o.getId(), "Retrait d'un objectif saisi en double" + (evaluationBloquante != null ? " (aussi retiré de la fiche d'évaluation)" : ""),
                salarie.getNomComplet() + " : " + exercice + " : " + o.getLibelle());
        info("Doublon retiré", "« " + o.getLibelle() + " » ne figure plus qu'une fois" + (evaluationBloquante != null ? ", y compris dans la fiche d'évaluation." : "."));
        charger();
    }

    /** Le collaborateur peut contester un objectif validé tant qu'il n'a pas signé sa fiche. */
    public boolean isPeutContester(Objectif o) {
        return moi && !n1 && fiche != null && fiche.isTransmise() && !fiche.isSignee() && !fiche.isSigneeSalarie() && !isVerrouEvaluation()
                && o.isValide() && !o.isContestationEnAttente();
    }
    public boolean isPeutRetirerContestation(Objectif o) { return moi && o.isContestationEnAttente() && fiche != null && !fiche.isSignee(); }
    /** La hiérarchie traite la contestation : révision (modification) ou maintien motivé. */
    public boolean isPeutTraiterContestation(Objectif o) { return (n1 || hierarchie || dcht) && !moi && o.isContestationEnAttente() && !isVerrouEvaluation(); }

    public void preparerContestation(Objectif o) { edit = o; motifContestation = null; commentaireContestation = null; }

    public void contester() {
        if (edit == null) return;
        Objectif x = objectifDAO.find(edit.getId());
        if (x == null || !isPeutContester(x)) { cd.mura.hrx.utils.Dialogue.erreur("Demande impossible", "La révision de cet objectif ne peut plus être demandée (fiche déjà signée par vous ou évaluation en cours)."); return; }
        if (motifContestation == null || !Objectif.MOTIFS_CONTESTATION.containsKey(motifContestation)) { error("Motif requis", "Choisissez la raison de votre demande de révision."); return; }
        if (commentaireContestation == null || commentaireContestation.trim().length() < 10) { error("Explication requise", "Expliquez en quelques mots pourquoi cet objectif doit être revu (10 caractères au moins)."); return; }
        x.setContestationStatut(Objectif.CONTEST_EN_ATTENTE); x.setContestationMotif(motifContestation);
        x.setContestationCommentaire(commentaireContestation.trim()); x.setDateContestation(new Date());
        x.setContestationReponse(null); x.setDateReponseContestation(null);
        objectifDAO.save(x);
        boolean signatureAnnulee = fiche.isSigneeN1();
        if (signatureAnnulee) {   // la fiche revient au N+1 : sa signature est annulée pour qu'il puisse réviser
            fiche.setDateSignatureN1(null); fiche.setSignataireN1(null); fiche.setStatut(FicheObjectifs.EN_COURS);
            fiche = objectifDAO.saveFiche(fiche);
        }
        auditService.updated("Objectifs", "Objectif", x.getId(), "Demande de révision d'un objectif par le collaborateur",
                salarie.getNomComplet() + " : " + x.getLibelle() + "\nMotif : " + x.getContestationMotifLabel() + "\n" + x.getContestationCommentaire());
        try { notifications.objectifConteste(objectifDAO.findFiche(fiche.getId()), x); } catch (Exception ex) { }
        org.primefaces.PrimeFaces.current().ajax().addCallbackParam("ok", true);
        cd.mura.hrx.utils.Dialogue.succes("Demande de révision envoyée", "Votre N+1 est prévenu par e-mail. Il peut réviser l'objectif ou le maintenir en motivant sa réponse ; la fiche ne pourra être signée qu'ensuite."
                + (signatureAnnulee ? " Sa signature a été annulée pour lui permettre de modifier la fiche." : ""));
        charger();
    }

    public void retirerContestation(Objectif o) {
        Objectif x = objectifDAO.find(o.getId());
        if (x == null || !isPeutRetirerContestation(x)) return;
        x.setContestationStatut(null); x.setContestationMotif(null); x.setContestationCommentaire(null); x.setDateContestation(null);
        objectifDAO.save(x);
        auditService.updated("Objectifs", "Objectif", x.getId(), "Demande de révision retirée par le collaborateur", salarie.getNomComplet() + " : " + x.getLibelle());
        info("Demande de révision retirée", x.getLibelle());
        charger();
    }

    /** Révision : ouvre la fenêtre de modification de l'objectif contesté. */
    public void reviser(Objectif o) { modifier(o); reponseContestation = null; }

    public void preparerMaintien(Objectif o) { edit = o; reponseContestation = null; }

    public void maintenir() {
        if (edit == null) return;
        Objectif x = objectifDAO.find(edit.getId());
        if (x == null || !isPeutTraiterContestation(x)) return;
        if (reponseContestation == null || reponseContestation.trim().length() < 10) { error("Justification requise", "Expliquez au collaborateur pourquoi l'objectif est maintenu (10 caractères au moins)."); return; }
        x.setContestationStatut(Objectif.CONTEST_MAINTENU); x.setContestationReponse(reponseContestation.trim()); x.setDateReponseContestation(new Date());
        objectifDAO.save(x);
        auditService.updated("Objectifs", "Objectif", x.getId(), "Objectif maintenu après demande de révision", salarie.getNomComplet() + " : " + x.getLibelle() + "\nRéponse : " + x.getContestationReponse());
        try { notifications.contestationTraitee(objectifDAO.findFiche(fiche.getId()), x); } catch (Exception ex) { }
        org.primefaces.PrimeFaces.current().ajax().addCallbackParam("ok", true);
        cd.mura.hrx.utils.Dialogue.succes("Objectif maintenu", "Votre réponse est transmise au collaborateur par e-mail. La fiche peut maintenant être signée.");
        reponseContestation = null;
        charger();
    }

    public void supprimer(Objectif o) {
        if (!isPeutSupprimer(o)) { error("Suppression refusée", "Cet objectif ne peut pas être supprimé."); return; }
        objectifDAO.remove(o.getId());
        annulerTransmissionSiModifiee();
        annulerSignaturesSiModifieeParSalarie();
        auditService.deleted("Objectifs", "Objectif", o.getId(), "Suppression d'un objectif", salarie.getNomComplet() + " : " + o.getLibelle());
        info("Objectif supprimé", o.getLibelle());
        charger();
    }

    // exports
    public org.primefaces.model.StreamedContent getExportDocx() {
        if (fiche == null) return null;
        cd.mura.hrx.service.auth.Sceau s = sceau(cd.mura.hrx.entity.eval.DocumentAuthentifie.OBJECTIFS, fiche.getId(), "DOCX");
        byte[] data = exportService.docx(fiche, salarie, objectifs, natures, s);
        auditService.log("EXPORT", "Objectifs", "FicheObjectifs", fiche.getId(), "Export Word de la fiche d'objectifs" + avecCode(s), salarie.getNomComplet() + " : " + exercice, true);
        return org.primefaces.model.DefaultStreamedContent.builder().name(nomFichier("docx"))
                .contentType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                .stream(() -> new java.io.ByteArrayInputStream(data)).build();
    }
    public org.primefaces.model.StreamedContent getExportPdf() {
        if (fiche == null) return null;
        cd.mura.hrx.service.auth.Sceau s = sceau(cd.mura.hrx.entity.eval.DocumentAuthentifie.OBJECTIFS, fiche.getId(), "PDF");
        byte[] data = exportService.pdf(fiche, salarie, objectifs, natures, s);
        auditService.log("EXPORT", "Objectifs", "FicheObjectifs", fiche.getId(), "Export PDF de la fiche d'objectifs" + avecCode(s), salarie.getNomComplet() + " : " + exercice, true);
        return org.primefaces.model.DefaultStreamedContent.builder().name(nomFichier("pdf")).contentType("application/pdf")
                .stream(() -> new java.io.ByteArrayInputStream(data)).build();
    }
    /** Émet le sceau d'authentification de l'export ; en cas d'échec, l'export part sans sceau (incident journalisé). */
    private cd.mura.hrx.service.auth.Sceau sceau(String type, int id, String format) {
        if (id == 0) return null;
        try { return sceaux.emettre(type, id, format, loginBean.getUsers()); }
        catch (Exception ex) { java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.WARNING, "Sceau d'authentification non émis pour " + type + " " + id, ex); return null; }
    }
    private static String avecCode(cd.mura.hrx.service.auth.Sceau s) { return s == null ? "" : " - code " + s.code(); }
    private String nomFichier(String ext) {
        String n = java.text.Normalizer.normalize(s(salarie.getNom()) + "_" + s(salarie.getPrenom()), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replaceAll("[^A-Za-z0-9_]+", "_");
        return "MAF066_Fixation_Objectifs_" + exercice + "_" + n + "." + ext;
    }

    // ------------------------------------------------------------------ import d'une fiche par l'agent automatisé

    /** Objectif lu par l'agent automatisé, en revue : rien n'est enregistré tant que l'utilisateur n'a pas confirmé. */
    @Getter @Setter
    public static class Brouillon implements Serializable {
        private static final long serialVersionUID = 1L;
        private boolean retenu = true;
        private Integer natureId;
        private String activite, libelle, moyens, indicateur, cible, periodicite = Periodicite.TRIMESTRIEL.name();
        private boolean t1, t2, t3, t4;
        private LocalDate echeance;
        private int poids;
        /** Signalement affiché sur la ligne (doublon, rubrique devinée…). */
        private String alerte;
    }

    private List<Brouillon> brouillons = new ArrayList<>();
    private String missionLue, remarquesImport, fichierImporte, avertissementSalarie;
    /** Date d'embauche lue sur la fiche importée ; reprise sur le collaborateur seulement s'il n'en a pas encore. */
    private Date dateEmbaucheLue;
    private boolean reprendreEmbauche;
    /** Fonction lue sur la fiche importée ; reprise seulement si le collaborateur n'en a pas encore. */
    private String fonctionLue;
    private boolean reprendreFonction;
    public boolean isSansFonction() { return salarie != null && (salarie.getFonction() == null || salarie.getFonction().isBlank()); }
    public boolean isSansDateEmbauche() { return salarie != null && salarie.getDateEmbauche() == null; }
    public String getDateEmbaucheLueTexte() { return dateEmbaucheLue == null ? "" : new java.text.SimpleDateFormat("dd/MM/yyyy").format(dateEmbaucheLue); }
    /** La date lue diffère de celle déjà enregistrée (au jour près). */
    public boolean isDateEmbaucheDifferente() {
        if (dateEmbaucheLue == null || salarie == null || salarie.getDateEmbauche() == null) return false;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd");
        return !f.format(dateEmbaucheLue).equals(f.format(salarie.getDateEmbauche()));
    }
    private boolean reprendreMission;

    private static final Map<String, String> TYPES_IMPORT = Map.of("pdf", "application/pdf", "jpg", "image/jpeg", "jpeg", "image/jpeg",
            "png", "image/png", "webp", "image/webp", "docx", "docx", "doc", "doc", "txt", "text/plain");

    public boolean isPeutImporter() { return isPeutFixer() || isPeutProposer(); }
    public boolean isIaActive() {
        cd.mura.hrx.entity.config.App a = appDAO.findFirst();
        return a != null && Boolean.TRUE.equals(a.getIaActive());
    }
    public long getNbRetenus() { return brouillons.stream().filter(b -> b.isRetenu() && b.getLibelle() != null && !b.getLibelle().isBlank()).count(); }

    /** Fait lire une fiche d'objectifs (Word, PDF, scan, photo) par l'agent automatisé puis ouvre la revue. */
    public void importerFiche(org.primefaces.event.FileUploadEvent e) {
        if (e.getPhaseId() != jakarta.faces.event.PhaseId.INVOKE_APPLICATION) {
            e.setPhaseId(jakarta.faces.event.PhaseId.INVOKE_APPLICATION);
            e.queue();
            return;
        }
        if (!isPeutImporter()) { error("Import impossible", "La fiche n'est pas modifiable."); return; }
        cd.mura.hrx.entity.config.App app = appDAO.findFirst();
        if (app == null || !Boolean.TRUE.equals(app.getIaActive())) { error("Agent automatisé désactivé", "Activez l'analyse de documents par l'agent automatisé dans Paramètres > Agent automatisé."); return; }
        try {
            String nom = e.getFile().getFileName();
            String ext = nom.contains(".") ? nom.substring(nom.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
            String mime = TYPES_IMPORT.get(ext);
            if (mime == null) { error("Format non pris en charge", "Fiche en Word (.doc ou .docx), PDF (même scanné), image ou texte."); return; }
            byte[] contenu = e.getFile().getContent();
            String texte = "docx".equals(ext) || "doc".equals(ext) || "txt".equals(ext) ? cd.mura.hrx.service.recrutement.AnalyseMoteur.texte(contenu, ext) : null;
            StringBuilder rub = new StringBuilder();
            for (NatureObjectif n : natures)
                rub.append(n.getCode()).append(" : ").append(n.getGroupe()).append(" - ").append(n.getLibelle())
                   .append(n.getAide() == null || n.getAide().isBlank() ? "" : " (" + n.getAide() + ")").append('\n');
            var lu = claude.lireObjectifs(app, contenu, mime, nom, texte, rub.toString(), exercice, getTrimestreDebut());
            preparerRevue(lu, nom);
            auditService.log("IMPORT", "Objectifs", "FicheObjectifs", fiche == null ? 0 : fiche.getId(), "Lecture d'une fiche d'objectifs par l'agent automatisé",
                    salarie.getNomComplet() + " : " + nom + " (" + brouillons.size() + " objectif(s) lu(s))", true);
            if (brouillons.isEmpty()) { error("Aucun objectif trouvé", "L'agent automatisé n'a trouvé aucun objectif dans « " + nom + " »."); return; }
            org.primefaces.PrimeFaces.current().ajax().update("frmImportObj:impCorps", "frmImportObj:impPied");
            org.primefaces.PrimeFaces.current().executeScript("PF('dlgImportObj').show()");
        } catch (Exception ex) {
            Throwable c = ex; while (c.getCause() != null && c.getCause() != c) c = c.getCause();
            error("Lecture de la fiche impossible", c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage());
        }
    }

    private void preparerRevue(cd.mura.hrx.service.recrutement.ClaudeCvService.FicheObjectifsLue lu, String nom) {
        fichierImporte = nom;
        brouillons = new ArrayList<>();
        missionLue = lu.mission() == null || lu.mission().isBlank() ? null : lu.mission().trim();
        reprendreMission = missionLue != null && (fiche == null || fiche.getMission() == null || fiche.getMission().isBlank());
        remarquesImport = lu.remarques() == null || lu.remarques().isBlank() ? null : lu.remarques().trim();
        dateEmbaucheLue = null;
        if (lu.dateEmbauche() != null && !lu.dateEmbauche().isBlank()) try {
            java.time.LocalDate d = java.time.LocalDate.parse(lu.dateEmbauche().trim());
            if (d.getYear() > 1950 && !d.isAfter(java.time.LocalDate.now()))
                dateEmbaucheLue = Date.from(d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());
        } catch (Exception ignored) { /* date illisible : non reprise */ }
        reprendreEmbauche = dateEmbaucheLue != null && isSansDateEmbauche();
        fonctionLue = lu.fonction() == null || lu.fonction().isBlank() ? null : coupe(lu.fonction().trim(), 150);
        reprendreFonction = fonctionLue != null && isSansFonction();
        avertissementSalarie = null;
        if (lu.salarie() != null && !lu.salarie().isBlank() && salarie.getNom() != null
                && !sansAccents(lu.salarie()).contains(sansAccents(salarie.getNom()).trim()))
            avertissementSalarie = "La fiche semble concerner « " + lu.salarie().trim() + " » et non " + salarie.getNomComplet() + ". Vérifiez le document.";
        if (lu.exercice() > 0 && lu.exercice() != exercice)
            avertissementSalarie = (avertissementSalarie == null ? "" : avertissementSalarie + " ") + "La fiche porte sur l'exercice " + lu.exercice() + ", vous êtes sur " + exercice + ".";
        Map<String, Integer> parCode = new HashMap<>();
        for (NatureObjectif n : natures) parCode.put(n.getCode().toUpperCase(Locale.ROOT), n.getId());
        Set<String> existants = new HashSet<>();
        for (Objectif o : objectifs) existants.add(sansAccents(o.getLibelle()).trim());
        int t0 = getTrimestreDebut();
        for (var o : lu.objectifs() == null ? List.<cd.mura.hrx.service.recrutement.ClaudeCvService.ObjectifLu>of() : lu.objectifs()) {
            if (o.libelle() == null || o.libelle().isBlank()) continue;
            Brouillon b = new Brouillon();
            b.setNatureId(o.rubrique() == null ? null : parCode.get(o.rubrique().trim().toUpperCase(Locale.ROOT)));
            if (b.getNatureId() == null) { b.setNatureId(natures.isEmpty() ? null : natures.get(0).getId()); b.setAlerte("Rubrique à vérifier"); }
            b.setActivite(coupe(o.activite(), 200)); b.setLibelle(coupe(o.libelle(), 600)); b.setMoyens(coupe(o.moyens(), 1000));
            recalerIndicateurCible(b, o.indicateur(), o.cible());
            b.setPeriodicite(Periodicite.of(o.periodicite() == null ? "" : o.periodicite().trim().toUpperCase(Locale.ROOT)).name());
            boolean aucun = !o.t1() && !o.t2() && !o.t3() && !o.t4();
            b.setT1(aucun ? t0 <= 1 : o.t1()); b.setT2(aucun ? t0 <= 2 : o.t2()); b.setT3(aucun ? t0 <= 3 : o.t3()); b.setT4(aucun || o.t4());
            if (o.echeance() != null && !o.echeance().isBlank()) try { b.setEcheance(LocalDate.parse(o.echeance().trim())); } catch (Exception ignored) { }
            b.setPoids(isPeutFixer() ? Math.max(0, Math.min(100, o.poids())) : 0);
            if (existants.contains(sansAccents(b.getLibelle()).trim())) { b.setRetenu(false); b.setAlerte("Déjà présent sur la fiche"); }
            brouillons.add(b);
        }
    }

    /**
     * Indicateur = énoncé mesurable complet ; cible = valeur courte, 100 % par défaut.
     * Si l'agent automatisé a placé un énoncé dans la cible (ou recopié l'indicateur), il revient dans l'indicateur et la cible repasse à 100 %.
     */
    static void recalerIndicateurCible(Brouillon b, String indicateur, String cible) {
        String ind = indicateur == null ? "" : indicateur.trim(), cib = cible == null ? "" : cible.trim();
        if (!cib.isEmpty() && !cibleCourte(cib)) {
            if (ind.isEmpty() || sansAccents(ind).equals(sansAccents(cib))) ind = cib;
            else if (!sansAccents(ind).contains(sansAccents(cib))) ind = ind + " ; " + cib;
            cib = "";
        }
        if (!ind.isEmpty() && sansAccents(ind).equals(sansAccents(cib))) cib = "";
        b.setIndicateur(coupe(ind, 400));
        b.setCible(cib.isEmpty() ? "100 %" : coupe(cib, 100));
    }

    /** Une cible est une valeur courte (« 100 % », « 0 incident », « ≤ 48 h », « 5 jours ») et non un énoncé. */
    static boolean cibleCourte(String c) {
        String x = c.trim();
        return x.length() <= 25 && x.split("\\s+").length <= 4;
    }

    public void toutRetenir() { boolean tous = brouillons.stream().allMatch(Brouillon::isRetenu); brouillons.forEach(b -> b.setRetenu(!tous)); }

    /** Enregistre les objectifs retenus : fixés (N+1, N+n, DCHT) ou proposés (le collaborateur), comme une saisie manuelle. */
    public void enregistrerImport() {
        if (!isPeutImporter()) { error("Import impossible", "La fiche n'est plus modifiable."); return; }
        List<Brouillon> l = brouillons.stream().filter(b -> b.isRetenu() && b.getLibelle() != null && !b.getLibelle().isBlank()).toList();
        if (l.isEmpty()) { error("Aucun objectif retenu", "Cochez au moins un objectif à enregistrer."); return; }
        for (Brouillon b : l) {
            if (b.getNatureId() == null) { error("Rubrique manquante", "Choisissez la rubrique de « " + b.getLibelle() + " »."); return; }
            if (!b.isT1() && !b.isT2() && !b.isT3() && !b.isT4()) { error("Période manquante", "Cochez au moins un trimestre pour « " + b.getLibelle() + " »."); return; }
        }
        boolean fixe = isPeutFixer();
        FicheObjectifs f = ficheOuCreer();
        int ordre = objectifs.size();
        List<Objectif> proposes = new ArrayList<>();
        for (Brouillon b : l) {
            Objectif o = new Objectif();
            o.setFiche(objectifDAO.refFiche(f.getId()));
            o.setNature(natureObjectifDAO.find(b.getNatureId()));
            o.setActivite(vide(b.getActivite())); o.setLibelle(b.getLibelle().trim()); o.setMoyens(vide(b.getMoyens()));
            o.setIndicateur(vide(b.getIndicateur())); o.setCible(vide(b.getCible())); o.setPeriodicite(b.getPeriodicite());
            o.setT1(b.isT1()); o.setT2(b.isT2()); o.setT3(b.isT3()); o.setT4(b.isT4()); o.setEcheance(b.getEcheance());
            o.setOrdre(++ordre);
            o.setCreePar(loginBean.getUsers().getId());
            if (fixe) { o.setPoids(b.getPoids()); o.setOrigine(Objectif.ORIGINE_N1); o.setStatut(Objectif.VALIDE); o.setValidePar(loginBean.getUsers().getId()); o.setDateValidation(new Date()); }
            else { o.setOrigine(Objectif.ORIGINE_SALARIE); o.setStatut(Objectif.PROPOSE); proposes.add(o); }
            objectifDAO.save(o);
        }
        boolean embaucheReprise = false, fonctionReprise = false;
        if ((reprendreEmbauche && dateEmbaucheLue != null) || (reprendreFonction && fonctionLue != null)) {
            Users u = userDAO.findAccountById(salarie.getId());
            List<String> repris = new ArrayList<>();
            // jamais d'écrasement d'une information déjà renseignée
            if (u != null && reprendreEmbauche && dateEmbaucheLue != null && u.getDateEmbauche() == null) {
                u.setDateEmbauche(dateEmbaucheLue); embaucheReprise = true;
                repris.add("date d'embauche " + getDateEmbaucheLueTexte());
            }
            if (u != null && reprendreFonction && fonctionLue != null && (u.getFonction() == null || u.getFonction().isBlank())) {
                u.setFonction(fonctionLue); fonctionReprise = true;
                repris.add("fonction « " + fonctionLue + " »");
            }
            if (!repris.isEmpty()) {
                if (userDAO.merge(u) == 1) {
                    salarie = userDAO.findAccountById(salarie.getId());
                    auditService.log("UPDATE", "Objectifs", "Users", u.getId(), "Fiche du collaborateur complétée depuis la fiche d'objectifs importée",
                            u.getNomComplet() + " : " + String.join(", ", repris) + " (« " + fichierImporte + " »)", true);
                } else { embaucheReprise = false; fonctionReprise = false; }
            }
        }
        if (reprendreMission && missionLue != null) {
            fiche = objectifDAO.findFiche(f.getId());
            fiche.setMission(coupe(missionLue, 3000));
            fiche = objectifDAO.saveFiche(fiche);
        }
        auditService.log("CREATE", "Objectifs", "FicheObjectifs", f.getId(), fixe ? "Fixation d'objectifs importés par l'agent automatisé" : "Propositions d'objectifs importées par l'agent automatisé",
                salarie.getNomComplet() + " : " + l.size() + " objectif(s) depuis « " + fichierImporte + " »", true);
        if (!proposes.isEmpty()) try { notifications.objectifPropose(objectifDAO.findFiche(f.getId()), proposes.get(0), loginBean.getUsers()); } catch (Exception ex) { }
        info(fixe ? l.size() + " objectif(s) fixé(s)" : l.size() + " proposition(s) envoyée(s) à votre hiérarchie",
                (fixe ? "Ils sont validés. Vérifiez la pondération puis faites signer la fiche." : "Votre N+1 les validera ou les refusera avec un motif.")
                        + (embaucheReprise ? " Date d'embauche renseignée : " + getDateEmbaucheLueTexte() + "." : "")
                        + (fonctionReprise ? " Fonction renseignée : " + fonctionLue + "." : ""));
        brouillons = new ArrayList<>();
        org.primefaces.PrimeFaces.current().ajax().addCallbackParam("ok", true);
        charger();
    }

    private static String coupe(String v, int n) { if (v == null || v.isBlank()) return null; v = v.trim(); return v.length() <= n ? v : v.substring(0, n - 1) + "…"; }
    private static String vide(String v) { return v == null || v.isBlank() ? null : v.trim(); }
    private static String sansAccents(String v) {
        return v == null ? "" : java.text.Normalizer.normalize(v, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    // utilitaires
    private static String s(String v) { return v == null ? "" : v; }
    private void redirect(String url) {
        try { FacesContext ctx = FacesContext.getCurrentInstance(); ctx.getExternalContext().redirect(ctx.getExternalContext().getRequestContextPath() + url); ctx.responseComplete(); }
        catch (IOException ignored) { }
    }
    private void info(String t, String d) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_INFO, t, d)); }
    private void error(String t, String d) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, t, d)); }
}
