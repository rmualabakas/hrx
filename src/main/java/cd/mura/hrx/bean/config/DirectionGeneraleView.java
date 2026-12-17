package cd.mura.hrx.bean.config;

import cd.mura.hrx.dao.eval.ModeleFicheDAO;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.service.AuditService;
import cd.mura.hrx.service.AuthorizationService;
import cd.mura.hrx.service.CircuitDgService;
import cd.mura.hrx.service.EvaluationService;
import cd.mura.hrx.service.EquipeService;
import cd.mura.hrx.utils.Dialogue;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Paramètres > Évaluations : membres de la Direction générale. Leurs collaborateurs directs reçoivent la fiche
 * « Direction générale » de la campagne, sauf fonctions en exception (secrétaires…) ou fiche imposée sur leur compte.
 */
@Named
@ViewScoped
@Getter @Setter
public class DirectionGeneraleView implements Serializable {

    private static final long serialVersionUID = 1L;

    @Inject private AuthorizationService authorization;
    @Inject private AuditService audit;
    @Inject private LoginBean loginBean;
    @EJB private EquipeService equipeService;
    @EJB private ModeleFicheDAO modeleFicheDAO;
    @EJB private CircuitDgService circuitDg;
    @EJB private EvaluationService evaluationService;

    /** Collaborateur rattaché à un membre de la DG, avec la fiche qui lui sera appliquée. */
    public record Rattache(Users membre, Users collaborateur, boolean ficheDg, String motif,
                           boolean circuitDg, String parcours, boolean exclu, boolean sansDcht) { }

    private List<Users> membres = new ArrayList<>();
    private List<Rattache> rattaches = new ArrayList<>();
    private Users nouveauMembre;

    @PostConstruct
    public void init() { charger(); }

    public void charger() {
        membres = modeleFicheDAO.membresDg();
        rattaches = new ArrayList<>();
        for (Users m : membres) {
            for (Users c : modeleFicheDAO.rattachesA(m.getId())) {
                String dg = modeleFicheDAO.motifFicheDg(c);
                boolean dansCircuit = circuitDg.applicable(c, m);
                rattaches.add(new Rattache(m, c, dg != null, modeleFicheDAO.explicationFiche(c),
                        dansCircuit, dansCircuit ? circuitDg.parcours(c, m) : "Circuit de son compte (" + circuitDg.motifExclusion(c) + ") : " + c.getParcoursLabel(), c.isHorsCircuitDg(), !c.isEtapeDcht()));
            }
        }
    }

    public List<Users> completer(String q) { return equipeService.rechercher(q, 0); }

    public void ajouter() {
        authorization.requireAnyPrivilege("CFG_EDIT", "EVAL_DCHT");
        if (nouveauMembre == null) { Dialogue.erreur("Personne non choisie", "Recherchez la personne puis sélectionnez-la dans la liste."); return; }
        if (modeleFicheDAO.definirMembreDg(nouveauMembre.getId(), true))
            audit.updated("Paramètres", "Users", nouveauMembre.getId(), "Ajout à la Direction générale", nouveauMembre.getNomComplet());
        nouveauMembre = null;
        charger();
    }

    public void retirer(Users m) {
        authorization.requireAnyPrivilege("CFG_EDIT", "EVAL_DCHT");
        if (modeleFicheDAO.definirMembreDg(m.getId(), false))
            audit.updated("Paramètres", "Users", m.getId(), "Retrait de la Direction générale", m.getNomComplet());
        charger();
    }

    /** Le Directeur général donne l'avis final, avant la DCHT, sur les évaluations faites par les autres membres de la DG. */
    public void designer(Users m) {
        authorization.requireAnyPrivilege("CFG_EDIT", "EVAL_DCHT");
        circuitDg.designer(m.getId());
        audit.updated("Paramètres", "Users", m.getId(), "Désignation du Directeur général (circuit d'évaluation)", m.getNomComplet());
        charger();
    }
    public boolean isDirecteurGeneralDesigne() { return membres.stream().anyMatch(Users::isDirecteurGeneral); }

    /** Exclut une personne du circuit Direction générale (elle reprend le circuit de son compte), ou l'y remet. */
    public void basculerCircuit(Rattache r) {
        authorization.requireAnyPrivilege("CFG_EDIT", "EVAL_DCHT");
        Users c = r.collaborateur();
        circuitDg.exclure(c.getId(), !r.exclu());
        evaluationService.appliquerCircuit(c.getId());
        audit.updated("Paramètres", "Users", c.getId(), r.exclu() ? "Remis dans le circuit Direction générale" : "Exclu du circuit Direction générale", c.getNomComplet());
        charger();
    }

    /**
     * Retire la validation DCHT (la fiche est archivée dès que le Directeur général s'est prononcé) ou la remet. Prévu pour le directeur
     * de la DCHT, que ses propres collaborateurs ne peuvent pas valider. Nul ne change ce réglage pour lui-même.
     */
    public void basculerDcht(Rattache r) {
        authorization.requireAnyPrivilege("CFG_EDIT", "EVAL_DCHT");
        Users c = r.collaborateur();
        if (estMoi(r)) { Dialogue.alerte("Votre propre circuit", "Un autre administrateur ou membre de la DCHT doit modifier ce réglage."); return; }
        boolean sans = !r.sansDcht();
        circuitDg.validationDcht(c.getId(), !sans);
        audit.updated("Paramètres", "Users", c.getId(), sans ? "Validation DCHT retirée du circuit d'évaluation" : "Validation DCHT remise dans le circuit d'évaluation", c.getNomComplet());
        int archivees = 0;
        if (sans) for (cd.mura.hrx.entity.eval.Evaluation e : evaluationService.finaliserEnAttenteDcht(c.getId())) {
            audit.updated("Évaluations", "Evaluation", e.getId(), "Fiche archivée sans validation DCHT", c.getNomComplet() + " : " + e.getCampagne().getLibelle());
            archivees++;
        }
        charger();
        Dialogue.succes(sans ? "Sans validation DCHT" : "Validation DCHT remise", !sans ? "Les prochaines fiches de " + c.getNomComplet() + " passeront de nouveau par la DCHT."
                : "La fiche de " + c.getNomComplet() + " sera archivée dès que le Directeur général se sera prononcé."
                + (archivees == 0 ? "" : archivees == 1 ? " Sa fiche, qui n'attendait plus que la DCHT, vient d'être archivée." : " " + archivees + " fiches qui n'attendaient plus que la DCHT viennent d'être archivées."));
    }
    /** Mon propre circuit : réglage non modifiable par moi. */
    public boolean estMoi(Rattache r) { return r.collaborateur().getId() == loginBean.getUsers().getId(); }

    public long nbCircuitDg() { return rattaches.stream().filter(Rattache::circuitDg).count(); }

    /** Administrateurs et DCHT désignent les membres de la Direction générale. */
    public boolean isPeutModifier() { return authorization.hasPrivilege("CFG_EDIT") || authorization.hasPrivilege("EVAL_DCHT"); }

    public long nbFicheDg() { return rattaches.stream().filter(Rattache::ficheDg).count(); }
}
