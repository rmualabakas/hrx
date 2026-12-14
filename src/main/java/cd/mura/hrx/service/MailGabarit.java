package cd.mura.hrx.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Mise en page commune des e-mails HRX, sobre et lisible : logo BGFIBank et titre centrés, filet,
 * texte aéré, un seul bouton, pied de page discret hors de la carte.
 * Styles en ligne et tableaux uniquement (Gmail, Outlook) ; le logo est intégré au message ({@link MailLogo}).
 */
public final class MailGabarit {

    private MailGabarit() { }

    static final String FONT = "'Segoe UI',Helvetica,Arial,sans-serif";
    static final String CANVAS = "#EEF2F5", SURFACE = "#FFFFFF", BORDER = "#E2E9ED";
    static final String TEXT_STRONG = "#0B2233", TEXT = "#2F4555", MUTED = "#5F7483";
    static final String PRIMARY = "#005A8D", NAVY = "#06324D", SAGE = "#8FA47D";

    /** Repère placé au début du corps : un bandeau (intérim, absence) peut y être inséré. */
    public static final String REPERE_CORPS = "<!--hx-corps-->";

    /**
     * @param titre      titre centré (texte brut)
     * @param accroche   première phrase (HTML déjà échappé)
     * @param corps      contenu (HTML déjà échappé)
     * @param ctaLibelle libellé du bouton (texte brut)
     * @param ctaUrl     lien du bouton, ou null
     * @param badge      petite mention au-dessus du titre (texte brut), ou null
     */
    public static String page(String titre, String accroche, String corps, String ctaLibelle, String ctaUrl, String badge) {
        return page(titre, accroche, corps, ctaLibelle, ctaUrl, badge, null);
    }

    /** Idem, avec l'adresse de l'application rappelée dans le pied de page ({@code urlApp} null ou vide : non affichée). */
    public static String page(String titre, String accroche, String corps, String ctaLibelle, String ctaUrl, String badge, String urlApp) {
        StringBuilder h = new StringBuilder(8_000);
        h.append("<!DOCTYPE html><html lang=\"fr\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
         .append("<meta name=\"color-scheme\" content=\"light\"><meta name=\"supported-color-schemes\" content=\"light\"><title>").append(esc(titre)).append("</title>")
         .append("<style>@media only screen and (max-width:600px){.hx-pad{padding-left:20px!important;padding-right:20px!important}}</style></head>")
         .append("<body style=\"margin:0;padding:0;background-color:").append(CANVAS).append(";-webkit-text-size-adjust:100%;\">");

        // texte d'aperçu affiché par la messagerie à côté de l'objet
        String apercu = texte(accroche);
        if (!apercu.isEmpty())
            h.append("<div style=\"display:none;max-height:0;max-width:0;overflow:hidden;opacity:0;mso-hide:all;font-size:1px;line-height:1px;color:").append(CANVAS).append(";\">")
             .append(esc(apercu.length() > 140 ? apercu.substring(0, 140) + "…" : apercu)).append("&#8203;&nbsp;&#8203;&nbsp;&#8203;&nbsp;</div>");

        h.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:").append(CANVAS)
         .append(";\"><tr><td align=\"center\" style=\"padding:32px 12px 28px 12px;\">");

        // carte
        h.append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"width:100%;max-width:600px;background-color:").append(SURFACE)
         .append(";border:1px solid ").append(BORDER).append(";border-radius:12px;border-collapse:separate;\">");
        h.append("<tr><td class=\"hx-pad\" align=\"center\" style=\"padding:34px 40px 0 40px;font-family:").append(FONT).append(";\">").append(logo()).append("</td></tr>");
        h.append("<tr><td class=\"hx-pad\" align=\"center\" style=\"padding:20px 40px 0 40px;font-family:").append(FONT).append(";\">");
        if (badge != null && !badge.isBlank())
            h.append("<p style=\"margin:0 0 6px 0;font-size:11.5px;line-height:16px;font-weight:700;letter-spacing:.6px;text-transform:uppercase;color:").append(MUTED).append(";\">")
             .append(esc(badge)).append("</p>");
        h.append("<h1 style=\"margin:0;font-size:22px;line-height:30px;font-weight:400;color:").append(TEXT_STRONG).append(";\">").append(esc(titre)).append("</h1></td></tr>");
        h.append("<tr><td class=\"hx-pad\" style=\"padding:22px 40px 0 40px;\"><div style=\"height:1px;line-height:1px;font-size:0;background-color:").append(BORDER).append(";\">&nbsp;</div></td></tr>");

        // corps
        h.append("<tr><td class=\"hx-pad\" style=\"padding:22px 40px 34px 40px;font-family:").append(FONT).append(";font-size:14.5px;line-height:23px;color:").append(TEXT).append(";\">")
         .append(REPERE_CORPS);
        if (accroche != null && !accroche.isBlank()) h.append("<p style=\"margin:0 0 18px 0;\">").append(accroche).append("</p>");
        h.append(corps == null ? "" : corps);
        if (ctaUrl != null && !ctaUrl.isBlank())
            h.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:26px 0 0 0;\"><tr><td style=\"background-color:").append(PRIMARY).append(";border-radius:8px;\">")
             .append("<a href=\"").append(escAttr(ctaUrl)).append("\" target=\"_blank\" style=\"display:inline-block;padding:12px 26px;font-family:").append(FONT)
             .append(";font-size:14.5px;line-height:20px;font-weight:600;color:#FFFFFF;text-decoration:none;\">").append(esc(ctaLibelle == null ? "Ouvrir HRX" : ctaLibelle)).append("</a></td></tr></table>");
        h.append("</td></tr></table>");

        // pied de page discret, hors de la carte
        h.append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"width:100%;max-width:600px;\"><tr>")
         .append("<td class=\"hx-pad\" align=\"center\" style=\"padding:18px 40px 0 40px;font-family:").append(FONT).append(";font-size:11.5px;line-height:18px;color:").append(MUTED).append(";\">")
         .append("<p style=\"margin:0 0 6px 0;\">Message automatique envoyé par HRX le ").append(LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")))
         .append(". Merci de ne pas y répondre : la suite se passe dans l’application.</p>");
        if (urlApp != null && !urlApp.isBlank()) {
            String u = urlApp.trim();
            h.append("<p style=\"margin:0 0 6px 0;\">Accéder à HRX : <a href=\"").append(escAttr(u)).append("\" target=\"_blank\" style=\"color:").append(PRIMARY)
             .append(";text-decoration:none;word-break:break-all;\">").append(esc(u.replaceFirst("^https?://", ""))).append("</a></p>");
        }
        h
         .append("<p style=\"margin:0 0 6px 0;\">Ce message est confidentiel. Si vous l’avez reçu par erreur, merci de le supprimer.</p>")
         .append("<p style=\"margin:0;color:#8A9BA8;\">© ").append(LocalDate.now().getYear()).append(" BGFIBank RDC · Direction du Capital Humain et de la Transformation</p>")
         .append("</td></tr></table>");

        h.append("</td></tr></table></body></html>");
        return h.toString();
    }

    /** Logo intégré (cid) ou, à défaut, « BGFIBank » en texte. */
    static String logo() {
        if (MailLogo.disponible())
            return "<img src=\"cid:" + MailLogo.CID + "\" width=\"104\" height=\"59\" alt=\"BGFIBank RDC\" style=\"display:block;width:104px;height:59px;border:0;outline:none;text-decoration:none;"
                    + "font-family:" + FONT + ";font-size:18px;font-weight:700;color:" + NAVY + ";\">";
        return "<span style=\"font-size:22px;line-height:26px;font-weight:800;color:" + NAVY + ";\">BGFI</span><span style=\"font-size:22px;line-height:26px;font-weight:400;color:" + SAGE + ";\">Bank</span>";
    }

    /** Encadré discret (bandeau d'intérim, message cité). */
    public static String encadre(String html) {
        return "<div style=\"margin:0 0 18px 0;padding:12px 16px;border-radius:10px;background-color:#F3F6F8;font-size:14px;line-height:22px;color:" + TEXT + ";\">" + html + "</div>";
    }

    static String texte(String html) {
        return html == null ? "" : html.replaceAll("<[^>]+>", "").replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replaceAll("\\s+", " ").trim();
    }
    static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
    static String escAttr(String s) { return esc(s).replace("'", "&#39;"); }
}
