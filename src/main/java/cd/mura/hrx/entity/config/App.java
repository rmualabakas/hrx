package cd.mura.hrx.entity.config;

import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import lombok.Getter;
import lombok.Setter;

import java.util.Date;

/** Paramétrage global de la plateforme HRX (une seule ligne) */
@Entity
@Setter
@Getter
@Table(name = "app")
public class App {
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Id
    @Column(name = "id")
    private int id;

    @Column(name = "nom_app", unique = true)
    @Basic(optional = false)
    private String nomApp = "HRX";

    @Column(name = "url")
    @Basic(optional = false)
    private String url;

    @Column(name = "statut")
    @Basic(optional = false)
    private int statut = 1;

    @Column(name = "date_creation")
    @Basic(optional = false)
    private Date dateCreation = new Date();

    @Column(name = "date_maj")
    @Basic(optional = false)
    private Date dateMaj = new Date();

    @Column(name = "admin_mail")
    @Email(message = "Veuillez saisir une adresse email valide")
    @Basic(optional = false)
    private String adminMail;

    // SMTP
    @Column(name = "host_smtp")
    private String hostSmtp;

    @Column(name = "expediteur_smtp")
    private String expediteurSmtp;

    @Column(name = "email_expediteur_smtp")
    @Email(message = "Veuillez saisir une adresse email valide")
    private String emailExpediteurSmtp;

    @Column(name = "type_smtp")
    private String typeSmtp;

    @Column(name = "user_smpt")
    private String userSmpt;

    @Column(name = "password_smpt")
    private String passwordSmtp;

    @Column(name = "port_smtp")
    private String portSmtp;

    // LDAP / Active Directory
    @Column(name = "ldap_server_name")
    private String ldapServerName;

    @Column(name = "ldap_domain_name")
    private String ldapDomainName;

    @Column(name = "ldap_port")
    private String ldapPort;

    @Column(name = "ldap_base_dn")
    private String ldapBaseDn;

    @Column(name = "ldap_bind_user")
    private String ldapBindUser;

    @Column(name = "ldap_bind_password")
    private String ldapBindPassword;

    // Fichiers
    /** Répertoire racine des fichiers (fiches PDF archivées, exports, logos). */
    @Column(name = "rep_base_fichier")
    private String repBaseFichier;

    @Column(name = "logo")
    private String logo;

    /** Onglet sélectionné par défaut sur la page de connexion : 2 = compte réseau (LDAP), 1 = compte local. */
    @Column(name = "mode_connexion_defaut")
    private Integer modeConnexionDefaut = 2;

    /** Rappels de fixation des objectifs (N+1 et DCHT), envoyés avec les relances planifiées. */
    @Column(name = "rappels_objectifs")
    private Boolean rappelsObjectifs = Boolean.TRUE;

    /** Dernier jour d'envoi des relances planifiées (évite un double envoi). */
    @Column(name = "derniere_relance")
    private java.time.LocalDate derniereRelance;

    /** Durée de la période d'essai, en mois : une recrue n'est pas éligible aux campagnes avant ce délai. */
    @Column(name = "duree_essai_mois")
    private Integer dureeEssaiMois = 6;

    /** Durée d'une période de stage, en mois : fin de stage = début du stage + cette durée (si elle n'est pas fixée). */
    @Column(name = "duree_stage_mois")
    private Integer dureeStageMois = 3;

    /** Seuil (en %) à partir duquel les objectifs sont considérés comme atteints dans le reporting. */
    @Column(name = "seuil_atteinte")
    private Integer seuilAtteinte = 85;

    /** {@code null} (ligne existante) = 6 mois. */
    public int getDureeEssai() { return dureeEssaiMois == null || dureeEssaiMois < 1 ? 6 : dureeEssaiMois; }
    /** {@code null} (ligne existante) = 3 mois. */
    public int getDureeStage() { return dureeStageMois == null || dureeStageMois < 1 ? 3 : dureeStageMois; }
    /** {@code null} (ligne existante) = 85 %. */
    public int getSeuilAtteinteEffectif() { return seuilAtteinte == null || seuilAtteinte < 1 ? 85 : seuilAtteinte; }

    public boolean isRappelsObjectifsActifs() { return rappelsObjectifs == null || rappelsObjectifs; }

    // Agent automatisé (présélection des CV) : API Claude d'Anthropic
    @Column(name = "ia_active")
    private Boolean iaActive = Boolean.FALSE;

    /** Clé d'API Anthropic. Jamais réaffichée ; à défaut, la variable d'environnement ANTHROPIC_API_KEY est utilisée. */
    @Column(name = "ia_cle_api", length = 500)
    private String iaCleApi;

    @Column(name = "ia_modele", length = 60)
    private String iaModele = "claude-opus-5-5";

    /** Profondeur de réflexion : low, medium, high. */
    @Column(name = "ia_effort", length = 10)
    private String iaEffort = "medium";

    /** Nombre de CV analysés en parallèle. */
    @Column(name = "ia_parallele")
    private Integer iaParallele = 3;

    // Relances automatiques (job quotidien)
    /** Interrupteur global du job quotidien d'emails (relances évaluateurs, échéances de campagne). */
    @Column(name = "notifications_actives")
    private Boolean notificationsActives = Boolean.TRUE;

    /** Jours d'envoi, ex. "1,2,3,4,5" (lundi → vendredi). */
    @Column(name = "notification_jour")
    private String notificationJour;

    @Column(name = "notification_heure")
    private String notificationHeure;

    @Column(name = "notification_minute")
    private String notificationMinute;

    /** Fonctions (mots-clés séparés par des virgules) évaluées avec la fiche standard même sous un membre de la Direction générale. */
    @Column(name = "dg_fonctions_standard", length = 500)
    private String dgFonctionsStandard;

    /** Notifications non déclenchées : codes {@code TypeNotification} séparés par des virgules (vide = toutes actives). */
    @Column(name = "notifications_desactivees", columnDefinition = "TEXT")
    private String notificationsDesactivees;

    public static final String DG_FONCTIONS_STANDARD_DEFAUT = "Secrétaire, Assistant";

    /** {@code null} (ligne existante) = actif. */
    public boolean isNotificationsActivees() {
        return !Boolean.FALSE.equals(notificationsActives);
    }

    public int hashCode() {
        return 1;
    }
}
