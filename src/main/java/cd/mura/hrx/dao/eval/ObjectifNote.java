package cd.mura.hrx.dao.eval;

import java.io.Serializable;

/**
 * Projection légère d'un objectif déjà noté (taux retenu par le N+1) d'un collaborateur ou du responsable,
 * pour le préremplissage de l'auto-évaluation par rapprochement sémantique. Évite tout chargement paresseux.
 */
public record ObjectifNote(int salarieId, String prenom, String nom, String postnom,
                           String libelle, String activite, String indicateur, String cible,
                           Integer realisationN1, boolean nonApplicableN1, String commentaireN1) implements Serializable {

    /** Nom affiché, même règle que Users.getNomComplet() : prénom, nom, postnom. */
    public String nomComplet() {
        StringBuilder b = new StringBuilder();
        if (prenom != null && !prenom.isBlank()) b.append(prenom.trim());
        if (nom != null && !nom.isBlank()) b.append(b.length() > 0 ? " " : "").append(nom.trim());
        if (postnom != null && !postnom.isBlank()) b.append(b.length() > 0 ? " " : "").append(postnom.trim());
        return b.toString();
    }
}
