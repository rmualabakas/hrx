package cd.mura.hrx.service;

import cd.mura.hrx.dao.eval.ModeleFicheDAO;
import cd.mura.hrx.entity.config.Users;
import jakarta.ejb.EJB;
import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Circuit « Direction générale » : auto-évaluation → N+1 (DG ou DGA) → Directeur général → DCHT.
 * Il s'applique à tout collaborateur évalué par un membre de la Direction générale, à la place du circuit réglé sur son compte, sauf
 * si sa fonction figure parmi les exceptions (secrétaires, assistants…) ou si la personne en a été exclue : elle garde alors son circuit.
 * La validation DCHT peut être retirée à une personne (le directeur de la DCHT) : sa fiche est alors archivée après le Directeur général.
 * Quand le Directeur général est lui-même l'évaluateur, il n'a pas d'avis supplémentaire à donner.
 */
@Stateless
public class CircuitDgService {

    @PersistenceContext(unitName = "PU")
    private EntityManager em;
    @EJB private ModeleFicheDAO modeles;

    public static final String PARCOURS = "Auto-évaluation → évaluation par le N+1 (Direction générale) → avis du Directeur général → validation DCHT";
    public static final String PARCOURS_PAR_DG = "Auto-évaluation → évaluation par le Directeur général → validation DCHT";
    private static final String FIN_DCHT = "validation DCHT", FIN_ARCHIVE = "fiche archivée, sans validation DCHT";

    private Users lire(Users u) { return u == null || u.getId() <= 0 ? null : em.find(Users.class, u.getId()); }
    private Users evaluateur(Users salarie, Users evaluateur) { return lire(evaluateur != null ? evaluateur : salarie.getSuperieurHierarchique()); }

    /** @param evaluateur évaluateur figé sur la fiche, null pour prendre le N+1 actuel */
    public boolean applicable(Users salarie, Users evaluateur) {
        Users s = lire(salarie);
        if (s == null) return false;
        Users n1 = evaluateur(s, evaluateur);
        return n1 != null && n1.isMembreDg() && !s.isHorsCircuitDg() && modeles.exceptionDg(s.getFonction()) == null;
    }

    /** Directeur général désigné ; à défaut, le plus haut membre de la DG au-dessus de l'évaluateur (lui compris). */
    public Users directeurGeneral(Users evaluateur) {
        List<Users> l = em.createQuery("select u from Users u where u.directeurGeneral = true and u.membreDg = true and u.statut = 1 order by u.id", Users.class).setMaxResults(1).getResultList();
        if (!l.isEmpty()) return l.get(0);
        Set<Integer> vus = new HashSet<>();
        Users haut = null;
        for (Users x = lire(evaluateur); x != null && x.isMembreDg() && vus.add(x.getId()); x = lire(x.getSuperieurHierarchique())) haut = x;
        return haut;
    }

    /** Id du Directeur général dont l'avis est attendu après le N+1, 0 s'il est lui-même l'évaluateur (ou l'évalué). */
    public int avisAttendu(Users salarie, Users evaluateur) {
        Users s = lire(salarie);
        Users n1 = s == null ? null : evaluateur(s, evaluateur);
        Users dg = n1 == null ? null : directeurGeneral(n1);
        return dg == null || dg.getId() == n1.getId() || dg.getId() == s.getId() ? 0 : dg.getId();
    }

    public String parcours(Users salarie, Users evaluateur) {
        Users s = lire(salarie);
        return parcours(avisAttendu(salarie, evaluateur) > 0, s == null || s.isEtapeDcht());
    }
    static String parcours(boolean avisDg, boolean validationDcht) {
        String p = avisDg ? PARCOURS : PARCOURS_PAR_DG;
        return validationDcht ? p : p.replace(FIN_DCHT, FIN_ARCHIVE);
    }

    /** Pourquoi ce collaborateur ne suit pas le circuit Direction générale alors que son N+1 en est membre ; null s'il le suit. */
    public String motifExclusion(Users salarie) {
        Users s = lire(salarie);
        if (s == null) return null;
        if (s.isHorsCircuitDg()) return "exclu du circuit Direction générale";
        String mot = modeles.exceptionDg(s.getFonction());
        return mot == null ? null : "sa fonction contient « " + mot + " »";
    }

    /** Collaborateurs dont le N+1 est membre de la DG et dont la fiche attend, après lui, l'avis de ce Directeur général. */
    public List<Users> suivisPar(int dgId) {
        List<Users> l = em.createQuery("select u from Users u left join fetch u.direction where u.superieurHierarchique.membreDg = true and u.statut = 1 order by u.nom, u.prenom", Users.class).getResultList();
        return l.stream().filter(u -> applicable(u, null) && avisAttendu(u, null) == dgId).toList();
    }

    /** Désigne le Directeur général parmi les membres de la DG (un seul à la fois). */
    public void designer(int userId) {
        for (Users u : em.createQuery("select u from Users u where u.directeurGeneral = true", Users.class).getResultList()) if (u.getId() != userId) u.setDirecteurGeneral(null);
        Users u = em.find(Users.class, userId);
        if (u != null && u.isMembreDg()) { u.setDirecteurGeneral(Boolean.TRUE); u.setDateMaj(new Date()); }
    }

    /** Retire (ou remet) la validation DCHT dans le circuit d'une personne. */
    public void validationDcht(int userId, boolean avec) {
        Users u = em.find(Users.class, userId);
        if (u != null) { u.setEtapeDcht(avec); u.setDateMaj(new Date()); }
    }

    public void exclure(int userId, boolean hors) {
        Users u = em.find(Users.class, userId);
        if (u != null) { u.setHorsCircuitDg(hors ? Boolean.TRUE : null); u.setDateMaj(new Date()); }
    }
}
