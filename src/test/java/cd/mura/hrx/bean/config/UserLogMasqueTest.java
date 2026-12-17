package cd.mura.hrx.bean.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UserLogMasqueTest {

    @Test
    void notesAppreciationsEtPourcentagesMasques() {
        assertEquals("Patrick KASONGO MULUMBA - note masquée", UserLogBean.masquer("Patrick KASONGO MULUMBA - note 18.8/20 (Bon)"));
        assertEquals("Percide LUMBU - note masquée | Objectif « Qualité » : • % → • %",
                UserLogBean.masquer("Percide LUMBU - nouvelle note 19.0/20 (Bon) | Objectif « Qualité » : 100 % → 90 %"));
        assertEquals("note masquée", UserLogBean.masquer("Note : 17,5 / 20"));
        assertEquals("Moyenne •/20 (Bon) ?".replace(" (Bon)", ""), UserLogBean.masquer("Moyenne 15/20 (Bon) ?"));
        assertEquals("Ajout à la Direction générale", UserLogBean.masquer("Ajout à la Direction générale"));
        assertNull(UserLogBean.masquer(null));
    }
}
