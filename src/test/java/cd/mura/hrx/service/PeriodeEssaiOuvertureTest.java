package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.EvaluationEssai;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** L'évaluation de fin de période d'essai s'ouvre pendant le dernier mois de l'essai, celle de CDD 45 jours avant le terme. */
class PeriodeEssaiOuvertureTest {

    @Test
    void finEssaiOuvrableTrenteJoursAvant() {
        LocalDate fin = LocalDate.of(2027, 3, 31);
        var e = new PeriodeEssaiService.Echeance(new Users(), EvaluationEssai.FIN_ESSAI_CDI, fin);
        assertEquals(fin.minusDays(30), PeriodeEssaiService.ouvrableLe(e));
    }

    @Test
    void finCddOuvrableQuaranteCinqJoursAvant() {
        LocalDate fin = LocalDate.of(2027, 3, 31);
        var e = new PeriodeEssaiService.Echeance(new Users(), EvaluationEssai.FIN_CDD, fin);
        assertEquals(fin.minusDays(45), PeriodeEssaiService.ouvrableLe(e));
    }

    private static Users creeLe(LocalDate d) {
        Users u = new Users(); u.setDateCreation(java.sql.Date.valueOf(d)); return u;
    }

    @Test
    void finEssaiAvantAjoutDansHrxReputeeFaite() {
        assertTrue(PeriodeEssaiService.anterieureAHrx(creeLe(LocalDate.of(2026, 11, 20)), LocalDate.of(2026, 7, 8)));
    }

    @Test
    void finEssaiApresAjoutDansHrxResteDue() {
        Users u = creeLe(LocalDate.of(2026, 11, 20));
        assertFalse(PeriodeEssaiService.anterieureAHrx(u, LocalDate.of(2026, 11, 20)));
        assertFalse(PeriodeEssaiService.anterieureAHrx(u, LocalDate.of(2026, 12, 15)));
    }
}
