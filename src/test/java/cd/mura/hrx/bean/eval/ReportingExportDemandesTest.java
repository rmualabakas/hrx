package cd.mura.hrx.bean.eval;

import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.Campagne;
import cd.mura.hrx.entity.eval.Evaluation;
import cd.mura.hrx.service.ReportingAgentService;
import cd.mura.hrx.service.ReportingExportService;
import cd.mura.hrx.service.ReportingPptxService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Les exports du reporting reprennent systématiquement les demandes et souhaits par thème. */
class ReportingExportDemandesTest {

    private static ReportingExportService.Donnees donnees() {
        Users u = new Users(); u.setNom("TESTA"); u.setPrenom("Alain"); u.setFonction("Analyste");
        Evaluation e = new Evaluation(); e.setId(7); e.setSalarie(u); e.setStatut(Evaluation.SOUMISE); e.setCommentaireSalarie("Je demande une augmentation de salaire");
        ReportingAgentService.Synthese sy = ReportingAgentService.synthesePasMotsCles(List.of(ReportingAgentService.fiche(1, e, "DSI")), "Agent désactivé");
        Campagne c = new Campagne(); c.setLibelle("Fin d'année 2026"); c.setExercice(2026); c.setType(Campagne.FIN_ANNEE);
        return new ReportingExportService.Donnees(c, "Toute la banque", 1, 0, new ReportingView.Agregat("Total", ""), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), Map.of(), 80, 0, sy);
    }

    @Test
    void excelAUneFeuilleDemandes() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(new ReportingExportService().excel(donnees())))) {
            var s = wb.getSheet("Demandes et souhaits");
            assertNotNull(s);
            StringBuilder t = new StringBuilder();
            s.forEach(r -> r.forEach(c -> t.append(c.toString()).append('|')));
            assertTrue(t.toString().contains("Revalorisation salariale"));
            assertTrue(t.toString().contains("Alain TESTA") || t.toString().contains("TESTA"));
        }
    }

    @Test
    void powerPointADiapositiveDemandes() throws Exception {
        try (XMLSlideShow ppt = new XMLSlideShow(new ByteArrayInputStream(new ReportingPptxService().pptx(donnees(), null)))) {
            assertTrue(ppt.getSlides().stream().anyMatch(sl -> "Demandes et souhaits des collaborateurs".equals(sl.getTitle())
                    || sl.getShapes().stream().anyMatch(sh -> sh instanceof org.apache.poi.xslf.usermodel.XSLFTextShape ts && ts.getText().contains("Demandes et souhaits"))));
        }
    }
}
