package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Users;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CircuitDgParcoursTest {

    @Test
    void sansValidationDchtLaFicheEstArchiveeApresLeDirecteurGeneral() {
        assertEquals("Auto-évaluation → évaluation par le Directeur général → fiche archivée, sans validation DCHT", CircuitDgService.parcours(false, false));
        assertTrue(CircuitDgService.parcours(true, false).endsWith("avis du Directeur général → fiche archivée, sans validation DCHT"));
        assertTrue(CircuitDgService.parcours(true, true).endsWith("validation DCHT"));
        assertFalse(CircuitDgService.parcours(true, true).contains("archivée"));
    }

    @Test
    void retirerLaValidationDchtGardeLesAutresEtapes() {
        Users u = new Users();
        u.setEtapeDcht(false);
        assertFalse(u.isEtapeDcht());
        assertTrue(u.isEtapeAuto() && u.isEtapeN1() && u.isEtapeDirecteur());
        u.setEtapeDcht(true);
        assertTrue(u.isCircuitComplet());
        assertNull(u.getCircuitEvaluation());
    }
}
