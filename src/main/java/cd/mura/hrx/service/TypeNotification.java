package cd.mura.hrx.service;

import java.util.*;

/**
 * Catalogue exhaustif des e-mails envoyés par HRX : un type par événement et par destinataire. Chaque envoi de
 * {@link NotificationService} porte son type ; l'administrateur coche dans Paramètres › Notifications ceux qui
 * sont déclenchés. Les types non cochés sont enregistrés dans {@code App.notificationsDesactivees}, si bien
 * qu'une notification ajoutée plus tard est active par défaut.
 */
public enum TypeNotification {

    // Campagne d'évaluation
    CAMPAGNE_OUVERTE(Famille.CAMPAGNE, "Ouverture de la campagne d'évaluation", "Collaborateur"),
    EVAL_RELANCE_INTEGRATION(Famille.CAMPAGNE, "Relance : collaborateur à intégrer à la campagne (envoyée manuellement)", "N+1"),

    // Fiche d'évaluation (MAF 159)
    EVAL_FICHE_OUVERTE(Famille.EVALUATION, "Fiche d'évaluation ouverte : auto-évaluation à renseigner", "Collaborateur"),
    EVAL_AUTO_ACCUSE(Famille.EVALUATION, "Accusé de réception de l'auto-évaluation", "Collaborateur"),
    EVAL_AUTO_A_EVALUER(Famille.EVALUATION, "Auto-évaluation reçue : évaluation à réaliser", "N+1"),
    EVAL_REALISEE_SALARIE(Famille.EVALUATION, "Évaluation réalisée par le N+1", "Collaborateur"),
    EVAL_REALISEE_A_LA_PLACE(Famille.EVALUATION, "Évaluation réalisée à la place du N+1", "N+1"),
    EVAL_VISA_N2(Famille.EVALUATION, "Visa à apposer sur une évaluation", "N+2"),
    EVAL_AVIS_DIRECTEUR(Famille.EVALUATION, "Avis du directeur à donner", "Directeur"),
    EVAL_A_VALIDER_DCHT(Famille.EVALUATION, "Évaluation à valider", "DCHT"),
    EVAL_RETOUR_SALARIE(Famille.EVALUATION, "Auto-évaluation retournée pour correction", "Collaborateur"),
    EVAL_RETOUR_N1(Famille.EVALUATION, "Évaluation retournée par la DCHT", "N+1"),
    EVAL_VALIDEE_SALARIE(Famille.EVALUATION, "Évaluation validée", "Collaborateur"),
    EVAL_VALIDEE_N1(Famille.EVALUATION, "Évaluation validée", "N+1"),
    EVAL_RELANCE_DCHT(Famille.EVALUATION, "Relance de la DCHT sur une fiche (envoyée manuellement)", "Acteur de l'étape en cours"),

    // Fixation des objectifs (MAF 066)
    OBJ_FICHE_A_SIGNER(Famille.OBJECTIFS, "Objectifs à consulter et signer", "Collaborateur"),
    OBJ_PROPOSE_N1(Famille.OBJECTIFS, "Objectif proposé par le collaborateur, à valider", "N+1"),
    OBJ_PROPOSE_ACCUSE(Famille.OBJECTIFS, "Accusé de réception d'un objectif proposé", "Collaborateur"),
    OBJ_TRAITE(Famille.OBJECTIFS, "Objectif proposé validé ou refusé", "Collaborateur"),
    OBJ_CONTESTE_N1(Famille.OBJECTIFS, "Demande de révision d'un objectif", "N+1"),
    OBJ_CONTESTE_ACCUSE(Famille.OBJECTIFS, "Accusé de réception d'une demande de révision", "Collaborateur"),
    OBJ_CONTESTATION_TRAITEE(Famille.OBJECTIFS, "Objectif révisé ou maintenu après demande de révision", "Collaborateur"),
    OBJ_SOUMISE_N1(Famille.OBJECTIFS, "Fiche complétée et signée par le collaborateur : à passer en revue", "N+1"),
    OBJ_SIGNEE_COLLAB(Famille.OBJECTIFS, "Fiche signée par le collaborateur : signature du N+1 attendue", "N+1"),
    OBJ_SIGNEE_SALARIE(Famille.OBJECTIFS, "Fiche d'objectifs signée", "Collaborateur"),
    OBJ_SIGNEE_N1(Famille.OBJECTIFS, "Fiche d'objectifs signée", "N+1"),

    // Équipe et rattachements
    EQUIPE_DEMANDE(Famille.EQUIPE, "Demande de rattachement à accepter ou refuser", "Personne sollicitée"),
    EQUIPE_REPONSE(Famille.EQUIPE, "Réponse à une demande de rattachement", "Demandeur"),
    EQUIPE_ARRIVEE(Famille.EQUIPE, "Un collaborateur rejoint l'équipe", "Nouveau N+1"),
    EQUIPE_DEPART(Famille.EQUIPE, "Un collaborateur change de N+1", "Ancien N+1"),
    EQUIPE_FICHE_MODIFIEE(Famille.EQUIPE, "Fiche du collaborateur mise à jour par son responsable", "Collaborateur"),

    // Période d'essai, CDD et stage (MAF 070)
    ESSAI_OUVERTE(Famille.ESSAI, "Évaluation de fin d'essai, de CDD ou de stage ouverte", "Collaborateur"),
    ESSAI_A_SIGNER(Famille.ESSAI, "Évaluation à signer", "Collaborateur"),
    ESSAI_AVIS_DIRECTEUR(Famille.ESSAI, "Avis du directeur à donner", "Directeur"),
    ESSAI_VISA_N2(Famille.ESSAI, "Visa facultatif", "N+2"),
    ESSAI_A_VALIDER_DCHT(Famille.ESSAI, "Évaluation à valider", "DCHT"),
    ESSAI_RETOURNEE(Famille.ESSAI, "Évaluation retournée pour correction", "N+1 évaluateur"),
    ESSAI_VALIDEE(Famille.ESSAI, "Évaluation validée", "Collaborateur et intervenants"),

    // Formations
    FORMATION_EVALUATION(Famille.FORMATION, "Évaluation à chaud ou à froid à remplir (et rappels)", "Participant"),
    FORMATION_AVIS_FROID(Famille.FORMATION, "Avis attendu sur l'évaluation à froid d'un collaborateur", "N+1"),

    // Congés et intérims
    CONGE_INTERIM_DESIGNE(Famille.CONGES, "Désignation comme intérim d'un collègue absent (congé, déplacement)", "Intérimaire"),
    CONGE_DECLARE_POUR_VOUS(Famille.CONGES, "Absence déclarée pour vous par votre N+1 ou la DCHT", "Collaborateur absent"),
    CONGE_RECAP_RETOUR(Famille.CONGES, "Récapitulatif des notifications reçues pendant l'absence", "Collaborateur de retour"),

    // Rappels et alertes automatiques (envoyés aux jours et à l'heure de l'onglet Relances)
    RAPPEL_OBJECTIFS_N1(Famille.RAPPELS, "Rappel : objectifs de l'équipe à fixer", "N+1"),
    RAPPEL_OBJECTIFS_DCHT(Famille.RAPPELS, "Point d'avancement de la fixation des objectifs par direction", "DCHT"),
    ALERTES_ACTEUR(Famille.RAPPELS, "Rappels et relances regroupés : actions en attente", "Tout acteur concerné"),
    ALERTES_CRITIQUES_RESPONSABLE(Famille.RAPPELS, "Actions d'un collaborateur en attente après plusieurs relances (copie pour information)", "Supérieur hiérarchique"),
    ALERTES_CRITIQUES_DCHT(Famille.RAPPELS, "Suivi des relances restées sans suite", "DCHT");

    public enum Famille {
        CAMPAGNE("Campagne d'évaluation", "pi-megaphone"),
        EVALUATION("Fiche d'évaluation (MAF 159)", "pi-star"),
        OBJECTIFS("Fixation des objectifs (MAF 066)", "pi-flag"),
        EQUIPE("Équipe et rattachements", "pi-sitemap"),
        ESSAI("Période d'essai, CDD et stage (MAF 070)", "pi-id-card"),
        FORMATION("Formations", "pi-book"),
        CONGES("Absences et intérims", "pi-calendar-minus"),
        RAPPELS("Rappels et alertes automatiques", "pi-bell");

        private final String libelle, icone;
        Famille(String libelle, String icone) { this.libelle = libelle; this.icone = icone; }
        public String getLibelle() { return libelle; }
        public String getIcone() { return icone; }
        public List<TypeNotification> getTypes() { return Arrays.stream(TypeNotification.values()).filter(t -> t.famille == this).toList(); }
    }

    private final Famille famille;
    private final String libelle, destinataire;

    TypeNotification(Famille famille, String libelle, String destinataire) { this.famille = famille; this.libelle = libelle; this.destinataire = destinataire; }

    public Famille getFamille() { return famille; }
    public String getLibelle() { return libelle; }
    public String getDestinataire() { return destinataire; }
    public String getCode() { return name(); }

    /**
     * Notifications qui demandent au destinataire d'agir en tant que responsable (N+1, N+2, directeur) : pendant son congé,
     * elles sont redirigées vers son intérim, qui peut traiter la fiche à sa place. Les autres (actions personnelles,
     * informations, rappels gelés, actions DCHT) sont mises de côté pour le récapitulatif de retour.
     */
    public boolean isDelegable() {
        return switch (this) {
            case EVAL_AUTO_A_EVALUER, EVAL_VISA_N2, EVAL_AVIS_DIRECTEUR, EVAL_RETOUR_N1,
                 OBJ_PROPOSE_N1, OBJ_CONTESTE_N1, OBJ_SOUMISE_N1, OBJ_SIGNEE_COLLAB,
                 ESSAI_AVIS_DIRECTEUR, ESSAI_VISA_N2, ESSAI_RETOURNEE -> true;
            default -> false;
        };
    }

    /** Seul le récapitulatif de retour échappe au contrôle de présence (il est envoyé au retour) ; tout autre e-mail à une personne absente est retenu. */
    public boolean isCongeExempt() { return this == CONGE_RECAP_RETOUR; }

    /** Codes désactivés, lus depuis la valeur stockée (codes séparés par des virgules). */
    public static Set<String> desactives(String stocke) {
        Set<String> s = new TreeSet<>();
        if (stocke != null) for (String c : stocke.split(",")) if (!c.isBlank()) s.add(c.trim());
        return s;
    }
}
