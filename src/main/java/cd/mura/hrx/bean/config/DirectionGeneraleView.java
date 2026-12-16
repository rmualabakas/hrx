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
    @EJB private EquipeService equipeService;
    @EJB private ModeleFicheDAO modeleFicheDAO;
    @EJB private CircuitDgService circuitDg;
    @EJB private EvaluationService evaluationService;

    /** Collaborateur rattaché à un membre de la DG, avec la fiche qui lui sera appliquée. */
    public record Rattache(Users membre, Users collaborateur, boolean ficheDg, String motif,
                           boolean circuitDg, String parcours, boolean exclu) { }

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
                        dansCircuit, dansCircuit ? circuitDg.parcours(c, m) : "Circuit de son compte (" + circuitDg.motifExclusion(c) + ") : " + c.getParcoursLabel(), c.isHorsCircuitDg()));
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
    public long nbCircuitDg() { return rattaches.stream().filter(Rattache::circuitDg).count(); }

    /** Administrateurs et DCHT désignent les membres de la Direction générale. */
    public boolean isPeutModifier() { return authorization.hasPrivilege("CFG_EDIT") || authorization.hasPrivilege("EVAL_DCHT"); }

    public long nbFicheDg() { return rattaches.stream().filter(Rattache::ficheDg).count(); }
}
