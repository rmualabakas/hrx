package cd.mura.hrx.bean.eval;

import cd.mura.hrx.entity.eval.NatureObjectif;
import cd.mura.hrx.entity.eval.Objectif;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Un objectif saisi deux fois : même rubrique, même libellé, à la casse, aux accents et aux espaces près. */
class ObjectifsDoublonTest {

    private static Objectif objectif(int nature, String libelle) {
        NatureObjectif n = new NatureObjectif(); n.setId(nature);
        Objectif o = new Objectif(); o.setNature(n); o.setLibelle(libelle); return o;
    }

    @Test
    void memeLibelleDansLaMemeRubrique() {
        assertEquals(ObjectifsView.cleDoublon(objectif(1, "Réduire les délais de traitement")),
                ObjectifsView.cleDoublon(objectif(1, "  reduire les  DÉLAIS de traitement ")));
    }

    @Test
    void autreRubriqueOuAutreLibelle() {
        assertNotEquals(ObjectifsView.cleDoublon(objectif(1, "Réduire les délais")), ObjectifsView.cleDoublon(objectif(2, "Réduire les délais")));
        assertNotEquals(ObjectifsView.cleDoublon(objectif(1, "Réduire les délais")), ObjectifsView.cleDoublon(objectif(1, "Réduire les coûts")));
    }
}
