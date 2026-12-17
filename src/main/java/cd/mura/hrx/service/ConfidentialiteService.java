package cd.mura.hrx.service;

import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Confidentialité des fiches (évaluations, objectifs, fins d'essai) : la hiérarchie voit vers le bas, jamais vers le haut ni entre
 * collègues de même niveau. Diriger une entité ou assurer un intérim n'ouvre donc ni la fiche d'un supérieur, ni celle d'un pair.
 * Seul le RH, garant du processus, voit toutes les fiches.
 */
@Stateless
public class ConfidentialiteService {

    @PersistenceContext(unitName = "PU")
    private EntityManager em;

    /** Personnes dont {@code lecteurId} ne peut pas voir les fiches : ses supérieurs à tous les niveaux et les collègues ayant le même N+1. */
    public Set<Integer> interdits(int lecteurId) {
        Map<Integer, Integer> n1 = new HashMap<>();
        for (Object[] r : em.createQuery("select u.id, u.superieurHierarchique.id from Users u where u.superieurHierarchique is not null", Object[].class).getResultList())
            n1.put((Integer) r[0], (Integer) r[1]);
        return interdits(lecteurId, n1);
    }

    public boolean interdit(int lecteurId, int salarieId) { return lecteurId != salarieId && interdits(lecteurId).contains(salarieId); }

    /** @param n1 N+1 de chaque personne */
    static Set<Integer> interdits(int lecteurId, Map<Integer, Integer> n1) {
        Set<Integer> l = new HashSet<>();
        Integer chef = n1.get(lecteurId);
        if (chef == null) return l;
        for (Map.Entry<Integer, Integer> e : n1.entrySet()) if (e.getValue().equals(chef)) l.add(e.getKey());
        for (Integer x = chef; x != null && l.add(x); ) x = n1.get(x);
        l.remove(lecteurId);
        return l;
    }
}
