package cd.mura.hrx.service;

import jakarta.activation.DataHandler;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;

import java.io.IOException;
import java.io.InputStream;

/**
 * Logo BGFIBank intégré aux e-mails (pièce « inline » référencée par {@code cid:logo-bgfi}) :
 * il s'affiche sans image distante, donc même quand la messagerie bloque les images externes.
 */
public final class MailLogo {

    /** Identifiant de contenu utilisé dans le HTML : {@code <img src="cid:logo-bgfi">}. */
    public static final String CID = "logo-bgfi";
    static final String RESSOURCE = "/mail/logo-bgfi.png";

    private static volatile byte[] cache;

    private MailLogo() { }

    /** Octets du logo, ou null si la ressource est absente (le gabarit affiche alors « BGFIBank » en texte). */
    public static byte[] octets() {
        byte[] b = cache;
        if (b == null) {
            try (InputStream in = MailLogo.class.getResourceAsStream(RESSOURCE)) {
                b = in == null ? new byte[0] : in.readAllBytes();
            } catch (IOException e) {
                b = new byte[0];
            }
            cache = b;
        }
        return b.length == 0 ? null : b;
    }

    public static boolean disponible() { return octets() != null; }

    /** Contenu du message : le HTML seul, ou un ensemble « related » (HTML + logo inline) quand le HTML cite le logo. */
    public static MimeMultipart contenu(String html) throws MessagingException {
        String h = html == null ? "" : html;
        MimeBodyPart htmlPart = new MimeBodyPart();
        htmlPart.setContent(h, "text/html; charset=UTF-8");
        MimeMultipart related = new MimeMultipart("related");
        related.addBodyPart(htmlPart);
        byte[] logo = octets();
        if (logo != null && h.contains("cid:" + CID)) {
            MimeBodyPart image = new MimeBodyPart();
            image.setDataHandler(new DataHandler(new ByteArrayDataSource(logo, "image/png")));
            image.setContentID("<" + CID + ">");
            image.setDisposition(MimeBodyPart.INLINE);
            image.setFileName("logo-bgfi.png");
            related.addBodyPart(image);
        }
        return related;
    }
}
