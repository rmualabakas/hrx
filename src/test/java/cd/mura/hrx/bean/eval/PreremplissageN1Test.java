package cd.mura.hrx.bean.eval;

import cd.mura.hrx.entity.eval.ObjectifEvaluation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Préremplissage de la colonne N+1 avec l'auto-évaluation, ligne par ligne, quels que soient les NA et commentaires. */
class PreremplissageN1Test {

    private static ObjectifEvaluation ligne(Integer pctSalarie, boolean naSalarie, String comSalarie) {
        ObjectifEvaluation o = new ObjectifEvaluation();
        o.setRealisationSalarie(pctSalarie); o.setNonApplicableSalarie(naSalarie); o.setCommentaireSalarie(comSalarie);
        return o;
    }

    @Test
    void repriseDUnPourcentage() {
        ObjectifEvaluation o = ligne(100, false, null);
        assertTrue(FicheView.preremplirN1(o));
        assertEquals(100, o.getRealisationN1()); assertFalse(o.isNonApplicableN1());
    }

    @Test
    void repriseDUnPourcentageNonAtteintAvecSonCommentaire() {
        ObjectifEvaluation o = ligne(60, false, "Retard fournisseur");
        assertTrue(FicheView.preremplirN1(o));
        assertEquals(60, o.getRealisationN1()); assertEquals("Retard fournisseur", o.getCommentaireN1());
    }

    @Test
    void repriseDUnNa() {
        ObjectifEvaluation o = ligne(null, true, "Projet suspendu");
        assertTrue(FicheView.preremplirN1(o));
        assertTrue(o.isNonApplicableN1()); assertNull(o.getRealisationN1()); assertEquals("Projet suspendu", o.getCommentaireN1());
    }

    /** Le cas remonté de la production : une ligne NA (ou commentée) ne doit pas bloquer la reprise des autres lignes. */
    @Test
    void uneLigneNaNEmpechePasLesAutres() {
        List<ObjectifEvaluation> lignes = List.of(ligne(100, false, null), ligne(null, true, "Hors périmètre"), ligne(75, false, "Partiel"), ligne(90, false, ""));
        // commentaire déjà repris sur la ligne NA (ancien comportement « tout ou rien » qui bloquait tout)
        lignes.get(1).setCommentaireN1("Hors périmètre");
        lignes.forEach(FicheView::preremplirN1);
        assertEquals(100, lignes.get(0).getRealisationN1());
        assertTrue(lignes.get(1).isNonApplicableN1());
        assertEquals(75, lignes.get(2).getRealisationN1());
        assertEquals(90, lignes.get(3).getRealisationN1());
    }

    @Test
    void neTouchePasUneLigneDejaSaisieParLeN1() {
        ObjectifEvaluation o = ligne(100, false, null);
        o.setRealisationN1(80); o.setCommentaireN1("Objectif partiellement atteint");
        assertFalse(FicheView.preremplirN1(o));
        assertEquals(80, o.getRealisationN1()); assertEquals("Objectif partiellement atteint", o.getCommentaireN1());
    }

    @Test
    void neTouchePasUneLigneMiseNaParLeN1() {
        ObjectifEvaluation o = ligne(100, false, null);
        o.setNonApplicableN1(true); o.setCommentaireN1("Annulé");
        assertFalse(FicheView.preremplirN1(o));
        assertTrue(o.isNonApplicableN1()); assertNull(o.getRealisationN1());
    }

    @Test
    void brouillonPartielDuN1LesLignesRestantesSontReprises() {
        ObjectifEvaluation faite = ligne(100, false, null); faite.setRealisationN1(95);
        ObjectifEvaluation restante = ligne(null, true, "NA");
        FicheView.preremplirN1(faite); FicheView.preremplirN1(restante);
        assertEquals(95, faite.getRealisationN1());
        assertTrue(restante.isNonApplicableN1());
    }

    @Test
    void garderLeCommentaireDuN1SIlEnAEcritUn() {
        ObjectifEvaluation o = ligne(50, false, "Salarié");
        o.setCommentaireN1("N+1");
        assertTrue(FicheView.preremplirN1(o));
        assertEquals(50, o.getRealisationN1()); assertEquals("N+1", o.getCommentaireN1());
    }

    @Test
    void ligneNonRenseigneeParLeSalarieResteVide() {
        ObjectifEvaluation o = ligne(null, false, null);
        assertFalse(FicheView.preremplirN1(o));
        assertNull(o.getRealisationN1()); assertFalse(o.isNonApplicableN1());
    }

    @Test
    void zeroPourcentEstReprisCommeUneValeur() {
        ObjectifEvaluation o = ligne(0, false, "Rien réalisé");
        assertTrue(FicheView.preremplirN1(o));
        assertEquals(0, o.getRealisationN1());
    }
}
