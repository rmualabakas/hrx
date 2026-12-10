package cd.mura.hrx.entity.eval;

import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import lombok.Getter;

/** Étape du processus d'évaluation telle qu'affichée (stepper) : calculée d'après la fiche et le circuit du collaborateur. */
@Getter
public class EtapeProcessus implements Serializable {

    public static final String FAIT = "done", EN_COURS = "current", A_VENIR = "todo", RETOURNEE = "returned";

    private final String titre, icone, acteur, etat, detail;
    private final Date date;
    private final boolean facultative;

    public EtapeProcessus(String titre, String icone, String acteur, String etat, Date date, String detail, boolean facultative) {
        this.titre = titre; this.icone = icone; this.acteur = acteur; this.etat = etat; this.date = date; this.detail = detail; this.facultative = facultative;
    }

    public boolean isFaite() { return FAIT.equals(etat); }
    public boolean isEnCours() { return EN_COURS.equals(etat) || RETOURNEE.equals(etat); }

    public String getInitiales() {
        if (acteur == null || acteur.isBlank()) return "";
        java.util.List<String> p = java.util.Arrays.stream(acteur.trim().split("\\s+"))
                .filter(w -> w.length() > 2 || w.equals(w.toUpperCase())).toList();   // ignore « du », « de », « la »
        if (p.isEmpty()) return acteur.substring(0, 1).toUpperCase();
        return (p.get(0).substring(0, 1) + (p.size() > 1 ? p.get(1).substring(0, 1) : "")).toUpperCase();
    }

    /** Ligne d'état : « Terminée le 12/01/2027 », « En cours », « À venir »… */
    public String getStatutTexte() {
        String d = date == null ? null : new SimpleDateFormat("dd/MM/yyyy").format(date);
        return switch (etat) {
            case FAIT -> d == null ? "Terminée" : "Terminée le " + d;
            case EN_COURS -> "En cours";
            case RETOURNEE -> "À corriger";
            default -> facultative ? "Facultative" : "À venir";
        };
    }

    public static int nbFaites(List<EtapeProcessus> l) { return (int) l.stream().filter(EtapeProcessus::isFaite).count(); }
}
