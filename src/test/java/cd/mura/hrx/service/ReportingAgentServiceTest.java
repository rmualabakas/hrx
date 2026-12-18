package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.Evaluation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReportingAgentServiceTest {

    private static Evaluation eval(String statut, String souhait, String commentaire, String propositions) {
        Users u = new Users(); u.setNom("KASONGO"); u.setPrenom("Grâce"); u.setFonction("Analyste");
        Evaluation e = new Evaluation();
        e.setSalarie(u); e.setStatut(statut); e.setSouhaitSalarie(souhait); e.setCommentaireSalarie(commentaire); e.setPropositions(propositions);
        return e;
    }
    private static ReportingAgentService.Reponse chercher(String theme, Evaluation e) {
        return ReportingAgentService.parMotsCles("q", ReportingAgentService.theme(theme), List.of(ReportingAgentService.fiche(1, e, "DSI")), null);
    }

    @Test
    void unBrouillonNEstPasLu() {
        assertNull(ReportingAgentService.fiche(1, eval(Evaluation.INITIEE, null, "Je veux une augmentation", null), "DSI"));
        assertNull(ReportingAgentService.fiche(1, eval(Evaluation.RETOURNEE, null, "Je veux une augmentation", null), "DSI"));
    }

    @Test
    void lesPropositionsDuN1NonTransmisesNeSontPasLues() {
        assertEquals(0, chercher("PROMOTION", eval(Evaluation.SOUMISE, null, "RAS", "Promotion proposée")).lignes().size());
        assertTrue(chercher("PROMOTION", eval(Evaluation.EVALUEE, null, "RAS", "Promotion proposée")).lignes().get(0).hierarchie());
    }

    @Test
    void motsClesSansAccentsEtApresApostrophe() {
        assertEquals(1, chercher("SALAIRE", eval(Evaluation.SOUMISE, null, "Demande d'augmentation", null)).lignes().size());
        assertEquals(1, chercher("SALAIRE", eval(Evaluation.SOUMISE, null, "Revoir ma RÉMUNÉRATION", null)).lignes().size());
        assertEquals(0, chercher("SALAIRE", eval(Evaluation.SOUMISE, null, "Rien à signaler", null)).lignes().size());
    }

    @Test
    void leSouhaitCocheSuffit() {
        ReportingAgentService.Ligne l = chercher("POSTE", eval(Evaluation.SOUMISE, "CHANGER_POSTE", null, null)).lignes().get(0);
        assertFalse(l.aConfirmer());
        assertFalse(l.hierarchie());
    }

    @Test
    void aucunNomDansCeQuiEstTransmis() {
        var f = ReportingAgentService.fiche(1, eval(Evaluation.SOUMISE, null, "Grâce à Patrick MBUYI, moi KASONGO, je progresse grâce à l'équipe", null), "DSI");
        String d = ReportingAgentService.decrire(f, ReportingAgentService.masque(List.of("KASONGO", "Grâce", "Patrick", "Mbuyi")));
        for (String n : List.of("KASONGO", "Grâce", "Patrick", "MBUYI")) assertFalse(d.contains(n), n);
        assertTrue(d.contains("grâce à l'équipe"));
    }

    @Test
    void syntheseParThemeCompteQuiDemande() {
        Evaluation a = eval(Evaluation.EVALUEE, null, "Je souhaite une augmentation de salaire", "Proposer une promotion"); a.setId(1);
        Evaluation b = eval(Evaluation.EVALUEE, null, "RAS", "Revaloriser son salaire"); b.setId(2);
        Evaluation c = eval(Evaluation.SOUMISE, "CHANGER_POSTE", null, null); c.setId(3);
        var s = ReportingAgentService.synthesePasMotsCles(List.of(ReportingAgentService.fiche(1, a, "DSI"), ReportingAgentService.fiche(2, b, "DCO"), ReportingAgentService.fiche(3, c, "DSI")), "test");
        var sal = s.groupes().stream().filter(g -> g.code().equals("SALAIRE")).findFirst().orElseThrow();
        assertEquals(2, sal.nbPersonnes());
        assertEquals(1, sal.nbParCollaborateur());
        assertEquals(1, sal.nbParHierarchie());
        assertEquals(1, s.groupes().stream().filter(g -> g.code().equals("POSTE")).findFirst().orElseThrow().nbPersonnes());
        assertEquals(3, s.nbPersonnes());
        assertEquals(ReportingAgentService.THEMES.size(), s.groupes().size(), "tous les thèmes, même à zéro");
        assertFalse(s.parAgent());
    }
}
