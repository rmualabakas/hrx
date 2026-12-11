package cd.mura.hrx.service.auth;

import com.itextpdf.io.image.ImageDataFactory;
import com.itextpdf.kernel.colors.DeviceRgb;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject;
import com.itextpdf.layout.Canvas;
import com.itextpdf.layout.element.Image;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.properties.TextAlignment;

/**
 * Appose le sceau d'authentification en bas à droite de chaque page PDF : QR code et deux lignes de texte
 * (code, date d'émission et mode de vérification). L'image du QR code n'est intégrée qu'une fois dans le document.
 * Les pages doivent réserver au moins 72 pt de marge basse ; le numéro de page se décale à gauche du QR code.
 */
public final class SceauPdf {

    /** Côté du QR code (pt) et décalage du numéro de page quand le sceau est présent. */
    public static final float QR = 40f, X_NUMERO_PAGE = 74f;
    private static final DeviceRgb NAVY = new DeviceRgb(0x1F, 0x38, 0x64), GRIS = new DeviceRgb(0x59, 0x59, 0x59);

    private final Sceau sceau;
    private PdfImageXObject qr;

    public SceauPdf(Sceau sceau) { this.sceau = sceau; }

    public void dessiner(Canvas cv, Rectangle ps, PdfFont reg, PdfFont bold) {
        if (qr == null) qr = new PdfImageXObject(ImageDataFactory.create(sceau.qrPng()));
        float x = ps.getRight() - 26 - QR, y = ps.getBottom() + 23;
        cv.add(new Image(qr).scaleAbsolute(QR, QR).setFixedPosition(x, y));
        cv.showTextAligned(new Paragraph(sceau.ligne1()).setFont(bold).setFontSize(6.5f).setFontColor(NAVY).setMargin(0), x - 6, y + 31, TextAlignment.RIGHT);
        cv.showTextAligned(new Paragraph(sceau.ligne2()).setFont(reg).setFontSize(5.5f).setFontColor(GRIS).setMargin(0), x - 6, y + 23.5f, TextAlignment.RIGHT);
    }
}
