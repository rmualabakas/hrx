package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Users;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** « Évaluation de fin d'essai déjà faite hors HRX » : proposée pour un contrat de moins de 12 mois, et l'essai n'est plus réclamé. */
class EssaiDejaFaitTest {

    private static Users embaucheLe(LocalDate d) {
        Users u = new Users(); u.setDateEmbauche(java.sql.Date.valueOf(d)); return u;
    }

    @Test
    void proposeePourUnContratDeMoinsDeDouzeMois() {
        assertTrue(PeriodeEssaiService.essaiDejaFaitProposable(embaucheLe(LocalDate.now().minusMonths(5))));
        assertFalse(PeriodeEssaiService.essaiDejaFaitProposable(embaucheLe(LocalDate.now().minusMonths(13))));
        assertFalse(PeriodeEssaiService.essaiDejaFaitProposable(new Users()));
    }

    @Test
    void nonProposeeSansPeriodeEssaiNiStage() {
        Users u = embaucheLe(LocalDate.now().minusMonths(5));
        u.setSansPeriodeEssai(true);
        assertFalse(PeriodeEssaiService.essaiDejaFaitProposable(u));
        Users s = embaucheLe(LocalDate.now().minusMonths(5));
        s.setTypeContrat(Users.STAGE);
        assertFalse(PeriodeEssaiService.essaiDejaFaitProposable(s));
    }

    @Test
    void toujoursProposeeUneFoisCochee() {
        Users u = embaucheLe(LocalDate.now().minusMonths(20));
        u.setEssaiDejaEvalue(true);
        assertTrue(PeriodeEssaiService.essaiDejaFaitProposable(u));
    }

    @Test
    void essaiDejaFaitNestPlusReclame() {
        Users u = embaucheLe(LocalDate.now().minusMonths(5));
        assertNotNull(PeriodeEssaiService.finEssai(u, 6));
        u.setEssaiDejaEvalue(true);
        assertNull(PeriodeEssaiService.finEssai(u, 6));
        assertTrue(u.isEssaiSansObjet());
    }
}
