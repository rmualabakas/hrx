package cd.mura.hrx.service;

import cd.mura.hrx.entity.eval.Evaluation;
import cd.mura.hrx.entity.eval.EvaluationCritere;
import cd.mura.hrx.entity.eval.ObjectifEvaluation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Retour au salarié : les reprises à l'identique sont libérées, les corrections du N+1 sont gardées. */
class RetourSalarieTest {

    private static ObjectifEvaluation ligne(Evaluation e, Integer s, boolean naS, String comS, Integer n1, boolean naN1, String comN1) {
        ObjectifEvaluation o = new ObjectifEvaluation();
        o.setRealisationSalarie(s); o.setNonApplicableSalarie(naS); o.setCommentaireSalarie(comS);
        o.setRealisationN1(n1); o.setNonApplicableN1(naN1); o.setCommentaireN1(comN1);
        e.getObjectifs().add(o);
        return o;
    }

    @Test
    void libereLesReprisesEtGardeLesEcarts() {
        Evaluation e = new Evaluation();
        ObjectifEvaluation identique = ligne(e, 100, false, null, 100, false, null);
        ObjectifEvaluation naRepris = ligne(e, null, true, "Hors périmètre", null, true, "Hors périmètre");
        ObjectifEvaluation ecart = ligne(e, 100, false, null, 70, false, "Non atteint");
        ObjectifEvaluation naDuN1 = ligne(e, 90, false, "Presque", null, true, "Annulé");
        ObjectifEvaluation commentaireModifie = ligne(e, 60, false, "Retard", 60, false, "Retard dû au fournisseur");
        EvaluationCritere critereRepris = new EvaluationCritere(); critereRepris.setAutoNiveau("B"); critereRepris.setNiveau("B"); e.getCriteres().add(critereRepris);
        EvaluationCritere critereCorrige = new EvaluationCritere(); critereCorrige.setAutoNiveau("A"); critereCorrige.setNiveau("C"); e.getCriteres().add(critereCorrige);

        EvaluationService.libererReprises(e);

        assertNull(identique.getRealisationN1()); assertFalse(identique.isNonApplicableN1());
        assertFalse(naRepris.isNonApplicableN1()); assertNull(naRepris.getCommentaireN1());
        assertEquals(70, ecart.getRealisationN1());
        assertTrue(naDuN1.isNonApplicableN1());
        assertEquals(60, commentaireModifie.getRealisationN1());
        assertNull(critereRepris.getNiveau());
        assertEquals("C", critereCorrige.getNiveau());
    }
}
