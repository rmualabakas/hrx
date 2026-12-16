package cd.mura.hrx.bean.eval;

import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.Evaluation;
import cd.mura.hrx.service.EvaluationService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SuiviRelanceTest {

    private static Users compte(int id) { Users u = new Users(); u.setId(id); return u; }

    private static Evaluation evaluee(Users salarie) {
        Evaluation e = new Evaluation();
        e.setSalarie(salarie); e.setStatut(Evaluation.EVALUEE);
        return e;
    }

    @Test
    void leDirecteurEstRelanceTantQueSonAvisEstAttendu() {
        Users salarie = compte(1), directeur = compte(2);
        var l = new SuiviEvaluationsView.Ligne(salarie, evaluee(salarie), null);
        l.attendreAvis(directeur, true);
        assertTrue(l.isRelancable());
        assertSame(directeur, l.getCibleRelance());
        assertEquals("Directeur général (avis à donner)", l.getCibleRelanceRole());
    }

    @Test
    void personneNEstRelanceQuandLAvisEstRendu() {
        Users salarie = compte(1);
        Evaluation e = evaluee(salarie);
        e.setDirecteur(compte(2)); e.setDateAvisDirecteur(new java.util.Date());
        assertFalse(new SuiviEvaluationsView.Ligne(salarie, e, null).isRelancable());
    }

    @Test
    void unMembreDchtNeValidePasSaPropreEvaluation() {
        Evaluation e = evaluee(compte(1));
        assertTrue(EvaluationService.estEvalue(e, compte(1)));
        assertFalse(EvaluationService.estEvalue(e, compte(2)));
        assertThrows(SecurityException.class, () -> new EvaluationService().valider(e, null, compte(1)));
    }
}
