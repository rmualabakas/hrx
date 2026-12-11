package cd.mura.hrx.service.auth;

import java.io.Serializable;
import java.util.Date;

/** Sceau d'authentification apposé en pied de page d'une fiche exportée : code unique et date d'émission. */
public record Sceau(String code, Date dateEmission) implements Serializable {

    public String dateLabel() { return new java.text.SimpleDateFormat("dd/MM/yyyy 'à' HH:mm").format(dateEmission); }

    /** Première ligne du sceau. */
    public String ligne1() { return "Document authentifié par HRX — code " + code; }

    /** Seconde ligne du sceau. */
    public String ligne2() { return "Émis le " + dateLabel() + " · vérifiable dans HRX : menu du compte › Vérifier un document"; }
}
