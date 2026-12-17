package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Direction;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ConfidentialiteServiceTest {

    /** 1 (DG) → 2, 3 (directeurs) ; 2 → 4, 5 ; 4 → 6 */
    private static final Map<Integer, Integer> N1 = Map.of(2, 1, 3, 1, 4, 2, 5, 2, 6, 4);

    @Test
    void niVersLeHautNiEntrePairs() {
        assertEquals(Set.of(5, 2, 1), ConfidentialiteService.interdits(4, N1));
        assertEquals(Set.of(3, 1), ConfidentialiteService.interdits(2, N1));
    }

    @Test
    void laHierarchieVoitTousCeuxDuBas() {
        assertTrue(ConfidentialiteService.interdits(1, N1).isEmpty());
        assertFalse(ConfidentialiteService.interdits(2, N1).contains(6));
    }

    @Test
    void uneBoucleHierarchiqueNeBloquePas() {
        assertEquals(Set.of(8), ConfidentialiteService.interdits(7, Map.of(7, 8, 8, 7)));
    }

    @Test
    void avisDuDirecteurJamaisDonneParSoiNiParUnPair() {
        Direction d = new Direction();
        d.setId(8); d.setDirigePar(20);
        assertEquals(20, Direction.responsableAvis(d, 30, 40, x -> null, h -> false));
        assertEquals(0, Direction.responsableAvis(d, 20, 40, x -> null, h -> false));
        assertEquals(0, Direction.responsableAvis(d, 30, 40, x -> null, h -> h == 20));
        assertEquals(20, Direction.responsableAvis(d, 30, 20, x -> null, h -> false));
    }
}
