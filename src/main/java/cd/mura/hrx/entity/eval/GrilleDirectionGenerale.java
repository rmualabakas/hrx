package cd.mura.hrx.entity.eval;

import java.util.List;

/**
 * Grille de la fiche MAF 158 « Fiche d'appréciation individuelle - Directeurs » (collaborateurs rattachés à la Direction générale).
 * Les critères sont des objectifs pré-remplis dans la fiche d'objectifs : le N+1 peut retirer ceux qui ne s'appliquent pas
 * (« si Manager », « si ordonnateur de budget »…) et ajuster les pondérations, qui totalisent 100 %.
 */
public final class GrilleDirectionGenerale {

    private GrilleDirectionGenerale() { }

    public static final String FORMAT = "MAF158";

    /** Famille de critères : rubrique d'objectifs (code) et intitulé MAF 158. */
    public record Famille(String numero, String natureCode, String titre) { }
    /** Critère : famille, sous-groupe (activité), libellé, indicateur, pondération. */
    public record Critere(String natureCode, String activite, String libelle, String indicateur, int poids) { }

    public static final List<Famille> FAMILLES = List.of(
            new Famille("I", "ACTIVITES_OPERATIONNELLES", "MAÎTRISE DES ACTIVITÉS DE LA FONCTION"),
            new Famille("II", "MAITRISE_RISQUES", "MAÎTRISE DES RISQUES GÉNÉRÉS PAR LES ACTIVITÉS OPÉRATIONNELLES MENÉES"),
            new Famille("III", "CONDUITE_PROJET", "MAÎTRISE DE LA GESTION DES PROJETS STRUCTURANTS"),
            new Famille("IV", "COORDINATION_EQUIPES", "MAÎTRISE LIÉE AU MANAGEMENT"),
            new Famille("V", "TENUE_PROCESSUS", "AUTRES OBJECTIFS SPÉCIFIQUES"),
            new Famille("VI", "TRAVAUX_FILIERE", "OBJECTIFS LIÉS AUX TRAVAUX EN FILIÈRE (si participant à une filière)"),
            new Famille("VII", "GESTION_BUDGET", "OBJECTIFS LIÉS À LA GESTION D'UN BUDGET (si ordonnateur de budget)"));

    private static final String RECOS = "Mise en œuvre des recommandations";
    private static final String DECIS = "Décisions mises en œuvre dans les délais / décisions à mettre en œuvre";
    private static final String RECO_IND = "Recommandations mises en œuvre dans les délais / recommandations à mettre en œuvre";

    public static final List<Critere> CRITERES = List.of(
            new Critere("ACTIVITES_OPERATIONNELLES", "Mise en œuvre du plan d'actions et objectifs spécifiques métiers",
                    "Mise en œuvre des actions du plan d'actions annuel dans les délais requis", "Actions réalisées dans les délais / actions à réaliser", 15),
            new Critere("ACTIVITES_OPERATIONNELLES", RECOS, "Mise en œuvre des recommandations des régulateurs", RECO_IND, 2),
            new Critere("ACTIVITES_OPERATIONNELLES", RECOS, "Mise en œuvre des décisions du Conseil d'administration", DECIS, 2),
            new Critere("ACTIVITES_OPERATIONNELLES", RECOS, "Mise en œuvre des décisions du COMEX", DECIS, 2),
            new Critere("ACTIVITES_OPERATIONNELLES", RECOS, "Mise en œuvre des décisions des comités spécialisés de la Direction générale", DECIS, 2),
            new Critere("ACTIVITES_OPERATIONNELLES", RECOS, "Mise en œuvre des recommandations de l'Audit interne", RECO_IND, 1),
            new Critere("ACTIVITES_OPERATIONNELLES", RECOS, "Mise en œuvre des préconisations du Contrôle permanent", RECO_IND, 1),
            new Critere("ACTIVITES_OPERATIONNELLES", "Reporting des activités", "Reporting mensuel des activités à la Direction générale",
                    "Nombre de reportings mensuels émis dans les délais / nombre de reportings mensuels à émettre", 4),
            new Critere("ACTIVITES_OPERATIONNELLES", "Reporting des activités", "Reporting IRIS", "Nombre de reportings IRIS émis dans les délais / nombre de reportings IRIS à émettre", 3),
            new Critere("ACTIVITES_OPERATIONNELLES", "Reporting des activités", "Reporting KRI",
                    "Indicateurs de mesure des risques remplis dans les délais / indicateurs de mesure des risques à remplir", 3),
            new Critere("MAITRISE_RISQUES", null, "Mise en œuvre des PAO/PAS", "PAO-PAS mis en œuvre dans les délais / PAO-PAS arrêtés", 5),
            new Critere("MAITRISE_RISQUES", null, "Analyse des comptes", "Nombre de comptes analysés / nombre de comptes à analyser", 5),
            new Critere("MAITRISE_RISQUES", null, "Maîtrise des principaux risques de la fonction (fiches Contrôle métier FCM)", "Niveau de maîtrise du risque maintenu à ≥ 90 % (= 100 %)", 5),
            new Critere("CONDUITE_PROJET", null, "Réalisation, dans les délais requis, des actions attribuées dans le cadre du projet", "Actions réalisées dans les délais / actions à réaliser", 5),
            new Critere("CONDUITE_PROJET", null, "Respect du budget alloué", "0 dépassement du budget alloué (= 100 %)", 5),
            new Critere("COORDINATION_EQUIPES", "Objectifs liés à l'animation des équipes (si manager)", "Tenue des réunions de la Direction",
                    "Nombre de réunions tenues / nombre de réunions à tenir", 3),
            new Critere("COORDINATION_EQUIPES", "Objectifs liés à l'animation des équipes (si manager)", "Suivi et diffusion des procédures",
                    "Nombre de procédures rédigées / nombre de procédures à rédiger", 3),
            new Critere("COORDINATION_EQUIPES", "Objectifs liés au transfert des compétences (si manager)",
                    "Accompagnement des collaborateurs dans la prise en main des activités en toute autonomie (évaluation des collaborateurs)",
                    "Nombre de collaborateurs identifiés pour le transfert des compétences / nombre de collaborateurs à former", 4),
            new Critere("TENUE_PROCESSUS", "Objectifs liés au pilotage d'un processus (si pilote de processus)", "Mise en œuvre des revues de processus",
                    "Nombre de décisions mises en œuvre / nombre de décisions à mettre en œuvre", 5),
            new Critere("TENUE_PROCESSUS", null, "Participation aux sessions de sensibilisation SSI", "Nombre de sensibilisations effectuées / nombre de sensibilisations à effectuer", 5),
            new Critere("TRAVAUX_FILIERE", null, "Participation aux réunions de la filière", "Nombre de participations aux rencontres / nombre de rencontres organisées par la filière", 10),
            new Critere("GESTION_BUDGET", null, "Suivi de la mise en œuvre des budgets affectés à la fonction", "0 dépassement du budget alloué", 10));

    public static Famille famille(String natureCode) { return FAMILLES.stream().filter(f -> f.natureCode().equals(natureCode)).findFirst().orElse(null); }
}
