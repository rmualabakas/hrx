package cd.mura.hrx.service.auth;

import com.itextpdf.kernel.colors.DeviceRgb;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.layout.Canvas;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.properties.TextAlignment;

/**
 * Appose le sceau d'authentification en bas à droite de chaque page PDF : deux lignes discrètes (code, date
 * d'émission et mode de vérification), au-dessus du numéro de page. Les pages réservent 72 pt de marge basse.
 */
public final class SceauPdf {

    private static final DeviceRgb NAVY = new DeviceRgb(0x1F, 0x38, 0x64), GRIS = new DeviceRgb(0x59, 0x59, 0x59);

    private final Sceau sceau;

    public SceauPdf(Sceau sceau) { this.sceau = sceau; }

    public void dessiner(Canvas cv, Rectangle ps, PdfFont reg, PdfFont bold) {
        float x = ps.getRight() - 40;
        cv.showTextAligned(new Paragraph(sceau.ligne1()).setFont(bold).setFontSize(6.5f).setFontColor(NAVY).setMargin(0), x, ps.getBottom() + 56, TextAlignment.RIGHT);
        cv.showTextAligned(new Paragraph(sceau.ligne2()).setFont(reg).setFontSize(5.5f).setFontColor(GRIS).setMargin(0), x, ps.getBottom() + 48.5f, TextAlignment.RIGHT);
    }
}
