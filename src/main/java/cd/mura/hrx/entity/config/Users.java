package cd.mura.hrx.entity.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;

@Getter
@Setter
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Entity

@Table(
        name = "users",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_login", columnNames = "login"),
                @UniqueConstraint(name = "uk_user_email", columnNames = "email")
        },
        indexes = {
                @Index(name = "idx_user_login", columnList = "login"),
                @Index(name = "idx_user_email", columnList = "email")
        }
)
public class Users implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    @Column(name = "id")
    private int id;

    @Basic(optional = false)
    @Column(name = "nom", nullable = false)
    @NotNull(message = "Vous devez saisir le nom de l'utilisateur")
    private String nom;

    @Basic(optional = false)
    @Column(name = "prenom", nullable = false)
    @NotNull(message = "Vous devez saisir le prenom de l'utilisateur")
    private String prenom;

    /** Post-nom (facultatif, usage RDC). */
    @Column(name = "postnom", length = 80)
    private String postnom;

    public static final String MASCULIN = "M", FEMININ = "F";

    /** Sexe : M (masculin) ou F (féminin) ; null = non renseigné. Donne la civilité Monsieur / Madame. */
    @Column(name = "sexe", length = 1)
    private String sexe;

    /** « Monsieur », « Madame » ou chaîne vide si le sexe n'est pas renseigné. */
    public String getCivilite() { return MASCULIN.equals(sexe) ? "Monsieur" : FEMININ.equals(sexe) ? "Madame" : ""; }
    /** Abréviation « M. » / « Mme » ou chaîne vide. */
    public String getCiviliteCourte() { return MASCULIN.equals(sexe) ? "M." : FEMININ.equals(sexe) ? "Mme" : ""; }
    /** Civilité suivie du nom complet (ex. « Madame Marie KABEYA »), ou le nom complet seul. */
    public String getNomAvecCivilite() { String c = getCivilite(); return c.isEmpty() ? getNomComplet() : c + " " + getNomComplet(); }

    /** Nom complet d'affichage : Prénom NOM Postnom. */
    public String getNomComplet() {
        StringBuilder b = new StringBuilder();
        if (prenom != null && !prenom.isBlank()) b.append(prenom.trim());
        if (nom != null && !nom.isBlank()) b.append(b.length() > 0 ? " " : "").append(nom.trim());
        if (postnom != null && !postnom.isBlank()) b.append(b.length() > 0 ? " " : "").append(postnom.trim());
        return b.toString();
    }

    @Basic(optional = false)
    @Column(name = "email")
    @Email(message = "Adresse email invalide")
    @Pattern(regexp = "(^[A-Za-z0-9+_.-]+@(.+)$)", message = "Merci de saisir une adresse email correcte")
    @NotNull(message = "Merci de renseigner une adresse email avant de continuer")
    private String email;

    @Basic(optional = false)
    @Column(name = "login", unique = true)
    @NotNull(message = "Merci de renseigner le login")
    private String login;

    /**
     * Hash déjà stocké ici ; non exposé en JSON
     */
    @Basic(optional = false)
    @Column(name = "password", nullable = false)
    @JsonIgnore
    private String password;

    @Column(name = "d_creation", columnDefinition = "DATE")
    private Date dateCreation = new Date();

    @Column(name = "d_maj", columnDefinition = "DATE")
    private Date dateMaj;

    @Column(name = "last_login")
    private Date lastLogin;

    @Column(name = "cree_par")
    private int creePar;

    @Column(name = "statut", length = 1)
    private int statut = 1;

    @Column(name = "editable", length = 1)
    private int editable = 1;

    @Column(name = "pass_change", length = 1)
    private int passChange = 1;

    @Column(name = "avatar")
    private String avatar;

    @Column(name = "phone")
    private String phone;

    // Données RH (HRX)

    /** Matricule du collaborateur dans le référentiel du personnel. */
    @Column(name = "matricule", length = 30, unique = true)
    private String matricule;

    /** Intitulé du poste / fonction occupée. */
    @Column(name = "fonction", length = 150)
    private String fonction;

    /** Catégorie professionnelle (cadre, agent de maîtrise, employé…) : conditionne le modèle de fiche. */
    @Column(name = "categorie", length = 60)
    private String categorie;

    @Column(name = "date_embauche", columnDefinition = "DATE")
    private Date dateEmbauche;

    /** Date de prise de fonction dans le poste actuel (distincte de l'embauche en cas de mutation ou de promotion). */
    @Column(name = "date_prise_fonction", columnDefinition = "DATE")
    private Date datePriseFonction;

    /** Date de prise de fonction retenue : celle saisie, sinon la date d'embauche (valeur par défaut). */
    public Date getPriseFonctionEffective() { return datePriseFonction != null ? datePriseFonction : dateEmbauche; }

    // Contrat de travail (fiche MAF 070 : fin de période d'essai, fin de CDD)

    public static final String CDI = "CDI", CDD = "CDD", STAGE = "STAGE";

    /** CDI, CDD ou STAGE ; null = non renseigné (traité comme un CDI). */
    @Column(name = "type_contrat", length = 10)
    private String typeContrat;

    /** Début du contrat en cours ; à défaut, la date d'embauche. */
    @Column(name = "date_debut_contrat", columnDefinition = "DATE")
    private Date dateDebutContrat;

    /** Échéance du CDD en cours. */
    @Column(name = "date_fin_contrat", columnDefinition = "DATE")
    private Date dateFinContrat;

    /** Date limite légale du CDD (au-delà, il ne peut plus être renouvelé). */
    @Column(name = "date_limite_contrat", columnDefinition = "DATE")
    private Date dateLimiteContrat;

    /** Nombre de prorogations (renouvellements) du CDD déjà effectuées. */
    @Column(name = "nb_prorogations")
    private int nbProrogations;

    /** Contrat sans période d'essai. */
    @Column(name = "sans_periode_essai")
    private boolean sansPeriodeEssai;

    /**
     * Évaluation de fin de période d'essai déjà faite hors HRX (sur papier, avant l'application) : elle n'est plus réclamée
     * et le collaborateur rejoint les campagnes annuelles.
     */
    @Column(name = "essai_deja_evalue", nullable = false, columnDefinition = "TINYINT(1) DEFAULT 0")
    private boolean essaiDejaEvalue;

    /** Plus aucune évaluation de fin de période d'essai à attendre : contrat sans essai, ou essai déjà évalué hors HRX. */
    public boolean isEssaiSansObjet() { return sansPeriodeEssai || essaiDejaEvalue; }

    /** Fin de période d'essai fixée au contrat ; à défaut, début du contrat + durée paramétrée. */
    @Column(name = "date_fin_essai", columnDefinition = "DATE")
    private Date dateFinEssai;

    public boolean isCdd() { return CDD.equals(typeContrat); }
    public static final String STAGE_ACADEMIQUE = "ACADEMIQUE", STAGE_PROFESSIONNEL = "PROFESSIONNEL";
    /** Type de stage : ACADEMIQUE ou PROFESSIONNEL (en-tête de la fiche de fin de stage). */
    @Column(name = "type_stage", length = 15)
    private String typeStage;

    /** Stagiaire : évalué en fin de stage sur sa propre fiche, hors campagnes annuelles. */
    public boolean isStagiaire() { return STAGE.equals(typeContrat); }
    public String getTypeContratLabel() { return CDD.equals(typeContrat) ? "CDD" : CDI.equals(typeContrat) ? "CDI" : STAGE.equals(typeContrat) ? "Stage" : ""; }

    /** Direction / entité de rattachement (taux de réalisation par direction). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "direction_id")
    private Direction direction;

    /** 1 = collaborateur évaluable dans les campagnes ; 0 = exclu (stagiaire, départ…). */
    @Column(name = "evaluable", length = 1)
    private int evaluable = 1;

    // ------------------------------------------------------------------ circuit et fiche d'évaluation

    public static final String ETAPE_AUTO = "AUTO", ETAPE_N1 = "N1", ETAPE_DIRECTEUR = "DIRECTEUR", ETAPE_DCHT = "DCHT";
    public static final java.util.List<String> ETAPES = java.util.List.of(ETAPE_AUTO, ETAPE_N1, ETAPE_DIRECTEUR, ETAPE_DCHT);
    public static final String FICHE_STANDARD = "STANDARD", FICHE_DG = "DG";

    /** Étapes du circuit d'évaluation de ce collaborateur (AUTO, N1, DIRECTEUR, DCHT, séparées par des virgules) ; null = circuit complet. */
    @Column(name = "circuit_evaluation", length = 40)
    private String circuitEvaluation;

    /** Membre de la Direction générale : ses collaborateurs directs sont évalués avec la fiche « Direction générale » de la campagne. */
    @Column(name = "membre_dg", nullable = false)
    private boolean membreDg;

    /** Directeur général : donne l'avis final avant la DCHT dans le circuit Direction générale (un seul parmi les membres de la DG). */
    @Column(name = "directeur_general")
    private Boolean directeurGeneral;
    public boolean isDirecteurGeneral() { return Boolean.TRUE.equals(directeurGeneral); }

    /** Exclu du circuit Direction générale : garde son propre circuit même s'il est évalué par un membre de la DG. */
    @Column(name = "hors_circuit_dg")
    private Boolean horsCircuitDg;
    public boolean isHorsCircuitDg() { return Boolean.TRUE.equals(horsCircuitDg); }

    /** Fiche d'évaluation imposée : null = automatique, STANDARD (même sous un membre de la DG) ou DG. */
    @Column(name = "fiche_evaluation", length = 10)
    private String ficheEvaluation;

    public boolean etape(String e) {
        return circuitEvaluation == null || circuitEvaluation.isBlank() || java.util.Arrays.asList(circuitEvaluation.split(",")).contains(e);
    }
    public java.util.List<String> getEtapesCircuit() { return ETAPES.stream().filter(this::etape).toList(); }
    public void setEtapesCircuit(java.util.List<String> l) {
        java.util.List<String> e = ETAPES.stream().filter(x -> l != null && l.contains(x)).toList();
        circuitEvaluation = e.size() == ETAPES.size() ? null : String.join(",", e);
    }
    private void basculerEtape(String e, boolean actif) {
        java.util.List<String> l = new java.util.ArrayList<>(getEtapesCircuit());
        if (actif && !l.contains(e)) l.add(e);
        if (!actif) l.remove(e);
        setEtapesCircuit(l);
    }
    public boolean isEtapeAuto() { return etape(ETAPE_AUTO); }
    public void setEtapeAuto(boolean v) { basculerEtape(ETAPE_AUTO, v); }
    public boolean isEtapeN1() { return etape(ETAPE_N1); }
    public void setEtapeN1(boolean v) { basculerEtape(ETAPE_N1, v); }
    public boolean isEtapeDirecteur() { return etape(ETAPE_DIRECTEUR); }
    public void setEtapeDirecteur(boolean v) { basculerEtape(ETAPE_DIRECTEUR, v); }
    public boolean isEtapeDcht() { return etape(ETAPE_DCHT); }
    public void setEtapeDcht(boolean v) { basculerEtape(ETAPE_DCHT, v); }
    public boolean isCircuitComplet() { return getEtapesCircuit().size() == ETAPES.size(); }
    public static String etapeLabel(String e) {
        return switch (e) { case ETAPE_AUTO -> "Auto-évaluation"; case ETAPE_N1 -> "N+1"; case ETAPE_DIRECTEUR -> "Directeur"; case ETAPE_DCHT -> "DCHT"; default -> e; };
    }
    /** Déroulé réel de l'évaluation selon les étapes cochées (null si le circuit est impossible : ni N+1 ni directeur). */
    public String getParcoursLabel() {
        if (!etape(ETAPE_N1) && !etape(ETAPE_DIRECTEUR)) return null;
        java.util.List<String> l = new java.util.ArrayList<>();
        if (etape(ETAPE_AUTO)) l.add("auto-évaluation");
        l.add(etape(ETAPE_N1) ? "évaluation par le N+1" : "évaluation par le directeur");
        if (etape(ETAPE_N1) && etape(ETAPE_DIRECTEUR)) l.add("avis du directeur");
        l.add(etape(ETAPE_DCHT) ? "validation DCHT" : "fiche définitive sans la DCHT");
        String s = String.join(" → ", l);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
    public String getCircuitLabel() { return String.join(" → ", getEtapesCircuit().stream().map(Users::etapeLabel).toList()); }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profil_id")
    private Profil profil;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "superieur_id")
    private Users superieurHierarchique;

    @OneToMany(mappedBy = "superieurHierarchique", fetch = FetchType.LAZY)
    private List<Users> subordonnes = new ArrayList<>();

    @ManyToMany(mappedBy = "membres", fetch = FetchType.LAZY)
    private Set<GroupeUtilisateur> groupesUtilisateur = new java.util.HashSet<>();

    /* Callbacks pour timestamps (sans changer les noms/colonnes) */
    @PrePersist
    void prePersist() {
        normaliserMatricule();
        if (dateCreation == null) {
            dateCreation = new Date();
        }
    }

    @PreUpdate
    void preUpdate() {
        normaliserMatricule();
        dateMaj = new Date();
    }

    /** Matricule vide = aucun matricule (null) : la contrainte d'unicité ne doit pas bloquer les comptes sans matricule. */
    private void normaliserMatricule() {
        if (matricule != null) { matricule = matricule.trim(); if (matricule.isEmpty()) matricule = null; }
    }

}
