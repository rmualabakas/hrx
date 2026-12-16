package cd.mura.hrx.bean.eval;

import cd.mura.hrx.entity.eval.Objectif;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Objectifs qu'un membre RH avait saisis et validés lui-même sur sa propre fiche : à soumettre au N+1. */
class ObjectifsAutoValidesTest {

    private static Objectif objectif(String statut, int creePar, Integer validePar) {
        Objectif o = new Objectif(); o.setStatut(statut); o.setCreePar(creePar); o.setValidePar(validePar); return o;
    }

    @Test
    void seulsLesObjectifsSaisisEtValidesParSoiSontRepris() {
        assertTrue(ObjectifsView.isAutoValide(objectif(Objectif.VALIDE, 68, 68), 68));
        assertFalse(ObjectifsView.isAutoValide(objectif(Objectif.VALIDE, 70, 70), 68));
        assertFalse(ObjectifsView.isAutoValide(objectif(Objectif.VALIDE, 68, 70), 68));
        assertFalse(ObjectifsView.isAutoValide(objectif(Objectif.PROPOSE, 68, null), 68));
    }

    @Test
    void laSelectionNeRetientQueLesPropositionsDeLaFiche() {
        Objectif a = objectif(Objectif.PROPOSE, 1, null), b = objectif(Objectif.PROPOSE, 1, null), c = objectif(Objectif.VALIDE, 1, 2);
        a.setId(1); b.setId(2); c.setId(3);
        var l = java.util.List.of(a, b, c);
        assertEquals(java.util.List.of(a), ObjectifsView.selection(l, "1, 3,999"));
        assertEquals(java.util.List.of(a, b), ObjectifsView.selection(l, "1,2"));
        assertTrue(ObjectifsView.selection(l, "").isEmpty());
        assertTrue(ObjectifsView.selection(l, null).isEmpty());
    }
}
