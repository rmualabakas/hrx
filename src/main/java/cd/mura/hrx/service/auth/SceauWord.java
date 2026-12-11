package cd.mura.hrx.service.auth;

import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;

/**
 * Appose le sceau d'authentification dans le pied de page Word : tableau sans bordure, texte (code, date
 * d'émission, mode de vérification) aligné à droite, QR code dans la cellule de droite.
 */
public final class SceauWord {

    private SceauWord() { }

    /** @param largeur largeur utile de la page en twips */
    public static void apposer(XWPFFooter footer, Sceau sceau, int largeur) {
        try {
            int wQr = 1000, wTxt = Math.max(2000, largeur - wQr);
            XWPFTable t = footer.createTable(1, 2);
            CTTblPr pr = t.getCTTbl().getTblPr() == null ? t.getCTTbl().addNewTblPr() : t.getCTTbl().getTblPr();
            if (pr.isSetTblBorders()) pr.unsetTblBorders();   // POI pose des bordures simples par défaut : on les remplace
            CTTblBorders b = pr.addNewTblBorders();
            for (CTBorder x : new CTBorder[]{b.addNewTop(), b.addNewBottom(), b.addNewLeft(), b.addNewRight(), b.addNewInsideH(), b.addNewInsideV()}) x.setVal(STBorder.NONE);
            CTTblWidth tw = pr.isSetTblW() ? pr.getTblW() : pr.addNewTblW(); tw.setType(STTblWidth.DXA); tw.setW(BigInteger.valueOf(wTxt + wQr));
            CTTblLayoutType lay = pr.isSetTblLayout() ? pr.getTblLayout() : pr.addNewTblLayout(); lay.setType(STTblLayoutType.FIXED);

            XWPFTableCell txt = t.getRow(0).getCell(0), img = t.getRow(0).getCell(1);
            largeur(txt, wTxt); largeur(img, wQr);
            txt.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER); img.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER);

            XWPFParagraph p1 = txt.getParagraphs().get(0); p1.setAlignment(ParagraphAlignment.RIGHT); p1.setSpacingAfter(0);
            run(p1, sceau.ligne1(), true, 7, "1F3864");
            XWPFParagraph p2 = txt.addParagraph(); p2.setAlignment(ParagraphAlignment.RIGHT); p2.setSpacingAfter(0);
            run(p2, sceau.ligne2(), false, 6, "595959");

            XWPFParagraph pi = img.getParagraphs().get(0); pi.setAlignment(ParagraphAlignment.RIGHT); pi.setSpacingAfter(0);
            pi.createRun().addPicture(new ByteArrayInputStream(sceau.qrPng()), XWPFDocument.PICTURE_TYPE_PNG, "sceau-" + sceau.code() + ".png", Units.toEMU(42), Units.toEMU(42));
        } catch (Exception ex) { throw new IllegalStateException("Sceau d'authentification Word impossible à apposer", ex); }
    }

    private static void largeur(XWPFTableCell c, int w) {
        CTTcPr pr = c.getCTTc().isSetTcPr() ? c.getCTTc().getTcPr() : c.getCTTc().addNewTcPr();
        CTTblWidth tw = pr.isSetTcW() ? pr.getTcW() : pr.addNewTcW(); tw.setType(STTblWidth.DXA); tw.setW(BigInteger.valueOf(w));
    }

    private static void run(XWPFParagraph p, String texte, boolean gras, double taille, String couleur) {
        XWPFRun r = p.createRun(); r.setText(texte); r.setBold(gras); r.setFontSize(taille); r.setColor(couleur); r.setFontFamily("Arial");
    }
}
