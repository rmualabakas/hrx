package cd.mura.hrx.service.auth;

import org.apache.poi.xwpf.usermodel.*;

/** Appose le sceau d'authentification dans le pied de page Word : deux lignes discrètes alignées à droite. */
public final class SceauWord {

    private SceauWord() { }

    public static void apposer(XWPFFooter footer, Sceau sceau) {
        XWPFParagraph p1 = footer.createParagraph(); p1.setAlignment(ParagraphAlignment.RIGHT); p1.setSpacingBefore(60); p1.setSpacingAfter(0);
        run(p1, sceau.ligne1(), true, 7, "1F3864");
        XWPFParagraph p2 = footer.createParagraph(); p2.setAlignment(ParagraphAlignment.RIGHT); p2.setSpacingAfter(0);
        run(p2, sceau.ligne2(), false, 6, "595959");
    }

    private static void run(XWPFParagraph p, String texte, boolean gras, double taille, String couleur) {
        XWPFRun r = p.createRun(); r.setText(texte); r.setBold(gras); r.setFontSize(taille); r.setColor(couleur); r.setFontFamily("Arial");
    }
}
