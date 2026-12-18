package cd.mura.hrx.entity.config;

import jakarta.persistence.*;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.Date;

/**
 * Demande de rattachement hiérarchique faite par un utilisateur :
 * soit il ajoute un collaborateur à son équipe (il en devient le N+1),
 * soit il indique qui est son N+1.
 * Le lien n'est appliqué qu'après acceptation de l'autre personne ; en attendant, il apparaît
 * dans l'organigramme du demandeur avec la mention « en attente de validation ».
 */
@Getter @Setter
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Entity
@Table(name = "demande_equipe", indexes = {
        @Index(name = "idx_demande_equipe_collab", columnList = "collaborateur_id, statut"),
        @Index(name = "idx_demande_equipe_n1", columnList = "n1_id, statut")})
public class DemandeEquipe implements Serializable {

    public static final String EN_ATTENTE = "EN_ATTENTE", ACCEPTEE = "ACCEPTEE", REFUSEE = "REFUSEE", ANNULEE = "ANNULEE";

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private int id;

    @Version
    private long version;

    /** Personne qui a fait la demande (le futur N+1, ou le collaborateur lui-même). */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "demandeur_id", nullable = false)
    private Users demandeur;

    /** Collaborateur dont le N+1 change. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "collaborateur_id", nullable = false)
    private Users collaborateur;

    /** N+1 proposé. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "n1_id", nullable = false)
    private Users n1;

    /** N+1 du collaborateur au moment de la demande (null s'il n'en avait pas). */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "ancien_n1_id")
    private Users ancienN1;

    @Column(nullable = false, length = 12)
    private String statut = EN_ATTENTE;

    /** Mot du demandeur, lu par la personne sollicitée. */
    @Column(length = 500)
    private String message;

    /** Intitulé de fonction proposé par le N+1 lors de l'ajout, appliqué à l'acceptation (null = inchangé). */
    @Column(name = "fonction_proposee", length = 150)
    private String fonctionProposee;

    /** Sexe proposé par le N+1 lors de l'ajout (M / F), appliqué à l'acceptation (null = inchangé). */
    @Column(name = "sexe_propose", length = 1)
    private String sexePropose;

    /** Direction proposée par le N+1 lors de l'ajout (par défaut la sienne), appliquée à l'acceptation (null = inchangée). */
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "direction_proposee_id")
    private Direction directionProposee;

    /** Le N+n indique que l'évaluation de fin de période d'essai a déjà été faite hors HRX ; appliqué à l'acceptation. */
    @Column(name = "essai_deja_evalue", nullable = false, columnDefinition = "TINYINT(1) DEFAULT 0")
    private boolean essaiDejaEvalue;

    @Column(name = "motif_refus", length = 500)
    private String motifRefus;

    @Column(name = "date_demande", nullable = false) @Temporal(TemporalType.TIMESTAMP) private Date dateDemande = new Date();
    @Column(name = "date_reponse") @Temporal(TemporalType.TIMESTAMP) private Date dateReponse;

    /** Vrai si le demandeur déclare son propre N+1 ; faux s'il ajoute un collaborateur à son équipe. */
    public boolean isDeclarationN1() { return demandeur != null && collaborateur != null && demandeur.getId() == collaborateur.getId(); }
    /** Personne qui doit accepter ou refuser. */
    public Users getDestinataire() { return isDeclarationN1() ? n1 : collaborateur; }
    public boolean isEnAttente() { return EN_ATTENTE.equals(statut); }
    /** Le demandeur place le collaborateur sous un membre de son équipe (le N+1 proposé n'est pas le demandeur). */
    public boolean isPourUnAutre() { return !isDeclarationN1() && demandeur != null && n1 != null && demandeur.getId() != n1.getId(); }
    /** La fonction proposée diffère de celle du collaborateur. */
    public boolean isFonctionChangee() { return fonctionProposee != null && !fonctionProposee.equals(collaborateur == null ? null : collaborateur.getFonction()); }
    /** La direction proposée diffère de celle du collaborateur. */
    public boolean isDirectionChangee() {
        if (directionProposee == null) return false;
        Direction actuelle = collaborateur == null ? null : collaborateur.getDirection();
        return actuelle == null || actuelle.getId() != directionProposee.getId();
    }
    public boolean isSexeChange() { return sexePropose != null && !sexePropose.equals(collaborateur == null ? null : collaborateur.getSexe()); }
    public String getSexeProposeLabel() { return Users.MASCULIN.equals(sexePropose) ? "Homme" : Users.FEMININ.equals(sexePropose) ? "Femme" : ""; }
    public String getStatutLabel() {
        return switch (statut) {
            case ACCEPTEE -> "Acceptée";
            case REFUSEE -> "Refusée";
            case ANNULEE -> "Annulée";
            default -> "En attente de validation";
        };
    }
}
