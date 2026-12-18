package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.App;
import cd.mura.hrx.entity.eval.BesoinFormation;
import cd.mura.hrx.entity.eval.Evaluation;
import cd.mura.hrx.service.recrutement.ClaudeCvService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.Serializable;
import java.text.Normalizer;
import java.util.*;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Agent du reporting : retrouve dans les fiches d'une campagne ce que les collaborateurs et leur hiérarchie demandent.
 * Les fiches transmises à l'agent sont numérotées et ne contiennent aucun nom ; HRX remet les noms à l'affichage.
 * Sans agent (désactivé ou injoignable), la recherche se fait par souhaits cochés et mots-clés.
 */
@ApplicationScoped
public class ReportingAgentService {

    private static final Logger LOG = Logger.getLogger(ReportingAgentService.class.getName());

    @Inject private ClaudeCvService claude;

    /** Question prête à l'emploi. {@code souhait} : case de la partie V qui y répond directement ; {@code mots} : racines sans accents. */
    public record Theme(String code, String libelle, String icone, String question, String souhait, List<String> mots) implements Serializable { }

    public static final List<Theme> THEMES = List.of(
            new Theme("SALAIRE", "Revalorisation salariale", "pi-wallet", "Qui demande une revalorisation salariale (augmentation, salaire, prime, rémunération) ?", null,
                    List.of("augmentation", "salaire", "salarial", "remuneration", "reevaluation", "revalorisation", "prime")),
            new Theme("POSTE", "Changer de poste", "pi-arrow-right-arrow-left", "Qui souhaite changer de poste ou évoluer vers une autre fonction ?", "CHANGER_POSTE",
                    List.of("changer de poste", "changement de poste", "autre poste", "nouveau poste", "nouvelle fonction", "evoluer vers", "reconversion")),
            new Theme("ENTITE", "Quitter son entité", "pi-sign-out", "Qui souhaite quitter son entité (mutation, transfert vers une autre direction, un autre département, service ou agence) ?", null,
                    List.of("mutation", "etre mute", "transfert", "etre transfere", "changer de direction", "changer de departement", "changer de service", "changer d'agence", "changer d'entite",
                            "autre direction", "autre departement", "autre service", "autre agence", "autre entite", "quitter", "rejoindre la direction", "mobilite")),
            new Theme("PROMOTION", "Avancement", "pi-chart-line", "Qui demande ou se voit proposer une promotion, un avancement ou davantage de responsabilités ?", null,
                    List.of("promotion", "avancement", "promu", "grade", "responsabilites")),
            new Theme("ACCOMPAGNEMENT", "Besoin d'accompagnement", "pi-users", "Qui exprime un besoin d'accompagnement, d'encadrement ou de soutien ?", "ACCOMPAGNEMENT",
                    List.of("accompagn", "encadr", "coaching", "soutien", "mentor")),
            new Theme("FORMATION", "Formation", "pi-book", "Qui demande une formation, et laquelle ?", null, List.of("formation", "former", "formee", "certification")),
            new Theme("CONDITIONS", "Conditions de travail", "pi-exclamation-circle", "Qui signale une difficulté : charge de travail, moyens insuffisants, tension ou mal-être ?", null,
                    List.of("charge de travail", "surcharge", "stress", "manque de", "insuffisan", "conflit", "difficulte", "epuis", "sous-effectif")));

    public static Theme theme(String code) { return THEMES.stream().filter(t -> t.code().equals(code)).findFirst().orElse(null); }

    /** Texte d'une fiche et sa rubrique ; {@code hierarchie} : écrit par le N+1, le directeur… et non par le collaborateur. */
    public record Texte(String source, String contenu, boolean hierarchie) implements Serializable { }
    public record Fiche(int numero, int evaluationId, String nom, String fonction, String direction, String statut, List<String> souhaits, List<Texte> textes, String resultats) implements Serializable { }
    /** Ligne de réponse. {@code reponse} : lecture de l'agent (vide sans agent). */
    public record Ligne(int evaluationId, String nom, String fonction, String direction, String statut, String source, boolean hierarchie, String extrait, String reponse, boolean aConfirmer) implements Serializable { }
    public record Reponse(String question, String synthese, List<Ligne> lignes, boolean parAgent, String avertissement, int nbFiches) implements Serializable {
        public long nbPersonnes() { return lignes.stream().map(Ligne::evaluationId).distinct().count(); }
    }

    /** Demandes d'un thème : chaque ligne est une demande (ou proposition) relevée dans une fiche. */
    public record Groupe(String code, String libelle, String icone, List<Ligne> lignes) implements Serializable {
        public long nbPersonnes() { return lignes.stream().map(Ligne::evaluationId).distinct().count(); }
        /** Collaborateurs qui le demandent eux-mêmes. */
        public long nbParCollaborateur() { return lignes.stream().filter(l -> !l.hierarchie()).map(Ligne::evaluationId).distinct().count(); }
        /** Collaborateurs pour qui seule la hiérarchie le propose. */
        public long nbParHierarchie() {
            Set<Integer> eux = new HashSet<>(); for (Ligne l : lignes) if (!l.hierarchie()) eux.add(l.evaluationId());
            return lignes.stream().filter(l -> l.hierarchie() && !eux.contains(l.evaluationId())).map(Ligne::evaluationId).distinct().count();
        }
        public String getDemandeurs() { return String.join(", ", lignes.stream().map(Ligne::nom).distinct().toList()); }
    }
    public record Synthese(List<Groupe> groupes, boolean parAgent, String avertissement, int nbFiches) implements Serializable {
        public long nbPersonnes() { return groupes.stream().flatMap(g -> g.lignes().stream()).map(Ligne::evaluationId).distinct().count(); }
        public long nbDemandes() { return groupes.stream().mapToLong(g -> g.lignes().size()).sum(); }
    }
    public static final Theme AUTRE = new Theme("AUTRE", "Autres souhaits", "pi-ellipsis-h", "Quels autres souhaits sont exprimés ?", null, List.of());

    /**
     * Toutes les demandes des fiches, rangées par thème : l'agent comprend les formulations variées d'une même demande.
     * Sans agent, chaque thème est cherché par souhaits cochés et mots-clés.
     */
    public Synthese synthese(App app, List<Fiche> fiches, Collection<String> noms) {
        if (!ClaudeCvService.disponible(app)) return synthesePasMotsCles(fiches, "L'agent automatisé est désactivé : demandes retrouvées par souhaits cochés et mots-clés, sans comprendre les formulations différentes. À vérifier.");
        try {
            Pattern masque = masque(noms);
            Map<Integer, Fiche> parNumero = new HashMap<>();
            Map<String, List<Ligne>> parTheme = new HashMap<>();
            StringBuilder lot = new StringBuilder();
            for (Iterator<Fiche> it = fiches.iterator(); it.hasNext(); ) {
                Fiche f = it.next();
                parNumero.put(f.numero(), f);
                lot.append(decrire(f, masque));
                if (lot.length() < TAILLE_LOT && it.hasNext()) continue;
                ClaudeCvService.ClassementDemandes r = claude.classerDemandes(app, lot.toString());
                if (r.demandes() != null) for (ClaudeCvService.DemandeClassee d : r.demandes()) {
                    Fiche x = parNumero.get(d.fiche());
                    if (x == null) continue;
                    String code = theme(s(d.theme()).trim().toUpperCase(Locale.ROOT)) != null ? d.theme().trim().toUpperCase(Locale.ROOT) : AUTRE.code();
                    parTheme.computeIfAbsent(code, k -> new ArrayList<>()).add(ligne(x, new ClaudeCvService.DemandeReporting(d.fiche(), d.source(), d.extrait(), d.resume(), d.certitude()), masque));
                }
                lot.setLength(0);
            }
            return new Synthese(groupes(parTheme), true, null, fiches.size());
        } catch (RuntimeException ex) {
            LOG.warning("HRX agent reporting (synthèse) : " + ex.getMessage());
            return synthesePasMotsCles(fiches, "L'agent automatisé n'a pas répondu (" + ex.getMessage() + ") : demandes retrouvées par souhaits cochés et mots-clés. À vérifier.");
        }
    }

    public static Synthese synthesePasMotsCles(List<Fiche> fiches, String avertissement) {
        Map<String, List<Ligne>> parTheme = new HashMap<>();
        for (Theme t : THEMES) parTheme.put(t.code(), new ArrayList<>(parMotsCles(t.question(), t, fiches, null).lignes()));
        return new Synthese(groupes(parTheme), false, avertissement, fiches.size());
    }

    /** Thèmes dans l'ordre de la liste, « Autres souhaits » en dernier ; les thèmes sans demande sont gardés (à zéro). */
    private static List<Groupe> groupes(Map<String, List<Ligne>> parTheme) {
        List<Groupe> g = new ArrayList<>();
        for (Theme t : THEMES) g.add(new Groupe(t.code(), t.libelle(), t.icone(), trier(parTheme.getOrDefault(t.code(), List.of()))));
        List<Ligne> autres = parTheme.getOrDefault(AUTRE.code(), List.of());
        if (!autres.isEmpty()) g.add(new Groupe(AUTRE.code(), AUTRE.libelle(), AUTRE.icone(), trier(autres)));
        return g;
    }

    /** Fiche lisible par l'agent : seulement ce qui a été soumis ou transmis (un brouillon d'auto-évaluation n'est pas lu). */
    public static Fiche fiche(int numero, Evaluation e, String direction) {
        boolean transmise = Evaluation.EVALUEE.equals(e.getStatut()) || Evaluation.VALIDEE.equals(e.getStatut());
        if (!transmise && !Evaluation.SOUMISE.equals(e.getStatut())) return null;
        List<Texte> t = new ArrayList<>();
        ajouter(t, "Commentaire du collaborateur", e.getCommentaireSalarie(), false);
        for (BesoinFormation b : e.getBesoinsFormation()) {
            boolean parEvalue = "EVALUE".equals(b.getOrigine());
            if (parEvalue || transmise) ajouter(t, "Besoin de formation" + (parEvalue ? " exprimé par le collaborateur" : " proposé par la hiérarchie"), b.getIntitule(), !parEvalue);
        }
        if (transmise) {
            ajouter(t, "Appréciation du N+1", e.getCommentaireEvaluateur(), true);
            ajouter(t, "Propositions du N+1", e.getPropositions(), true);
            ajouter(t, "Visa du N+2", e.getVisaN2(), true);
            ajouter(t, "Avis du directeur", e.getAvisDirecteur(), true);
            ajouter(t, "Demandes à valider (directeur)", e.getDemandesAValider(), true);
            ajouter(t, "Autres propositions (directeur)", e.getAutresPropositions(), true);
        }
        String r = transmise && e.getNoteGlobale() != null ? "note " + e.getNoteGlobale() + "/20, " + s(e.getAppreciation()) + ", " + Evaluation.niveauAtteinteLabel(e.getNiveauAtteinte()).toLowerCase(Locale.ROOT) : "pas encore noté";
        return new Fiche(numero, e.getId(), e.getSalarie().getNomComplet(), s(e.getSalarie().getFonction()), s(direction), e.getStatutLabel(), e.getSouhaits(), t, r);
    }
    private static void ajouter(List<Texte> t, String source, String v, boolean hierarchie) { if (v != null && !v.isBlank()) t.add(new Texte(source, v.trim(), hierarchie)); }

    /** Nombre de caractères de fiches par appel : au-delà, les fiches sont réparties sur plusieurs appels. */
    private static final int TAILLE_LOT = 150_000;

    /** @param noms noms et prénoms à masquer dans les textes libres */
    public Reponse interroger(App app, String question, Theme theme, List<Fiche> fiches, Collection<String> noms) {
        if (!ClaudeCvService.disponible(app)) return parMotsCles(question, theme, fiches, "L'agent automatisé est désactivé : résultat par souhaits cochés et mots-clés, à vérifier.");
        try {
            Pattern masque = masque(noms);
            Map<Integer, Fiche> parNumero = new HashMap<>();
            List<String> syntheses = new ArrayList<>();
            List<Ligne> lignes = new ArrayList<>();
            StringBuilder lot = new StringBuilder();
            for (Iterator<Fiche> it = fiches.iterator(); it.hasNext(); ) {
                Fiche f = it.next();
                parNumero.put(f.numero(), f);
                lot.append(decrire(f, masque));
                if (lot.length() < TAILLE_LOT && it.hasNext()) continue;
                ClaudeCvService.ReponseReporting r = claude.interrogerFiches(app, question, lot.toString());
                if (!s(r.synthese()).isBlank()) syntheses.add(r.synthese().trim());
                if (r.demandes() != null) for (ClaudeCvService.DemandeReporting d : r.demandes()) {
                    Fiche x = parNumero.get(d.fiche());
                    if (x != null) lignes.add(ligne(x, d, masque));
                }
                lot.setLength(0);
            }
            return new Reponse(question, String.join(" ", syntheses), trier(lignes), true, null, fiches.size());
        } catch (RuntimeException ex) {
            LOG.warning("HRX agent reporting : " + ex.getMessage());
            return parMotsCles(question, theme, fiches, "L'agent automatisé n'a pas répondu (" + ex.getMessage() + "). Résultat par souhaits cochés et mots-clés, à vérifier.");
        }
    }

    static String decrire(Fiche f, Pattern masque) {
        StringBuilder b = new StringBuilder("## Fiche ").append(f.numero()).append("\nFonction : ").append(f.fonction().isBlank() ? "non renseignée" : f.fonction())
                .append(" | Direction : ").append(f.direction()).append(" | Étape : ").append(f.statut()).append(" | Résultats : ").append(f.resultats())
                .append("\nSouhaits cochés : ").append(f.souhaits().isEmpty() ? "aucun" : String.join(" ; ", f.souhaits().stream().map(Evaluation::souhaitLabel).toList())).append('\n');
        for (Texte t : f.textes()) b.append(t.source()).append(" : ").append(masquer(t.contenu(), masque).replace('\n', ' ')).append('\n');
        return b.append('\n').toString();
    }

    /** Noms et prénoms (3 lettres au moins), avec une majuscule initiale ou tout en capitales : « Grâce » est masqué, pas « grâce à ». */
    static Pattern masque(Collection<String> noms) {
        Set<String> mots = new TreeSet<>(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        for (String n : noms) if (n != null) for (String m : n.trim().split("[\\s-]+")) if (m.length() >= 3) {
            String bas = m.toLowerCase(Locale.ROOT);
            mots.add(Character.toUpperCase(bas.charAt(0)) + bas.substring(1)); mots.add(m.toUpperCase(Locale.ROOT));
        }
        return mots.isEmpty() ? null : Pattern.compile("(?<![\\p{L}])(?:" + String.join("|", mots.stream().map(Pattern::quote).toList()) + ")(?![\\p{L}])");
    }
    static String masquer(String v, Pattern masque) { return masque == null ? v : masque.matcher(v).replaceAll("[nom]"); }

    /** L'extrait n'est cité que s'il figure vraiment dans la fiche ; sinon, c'est le texte de la rubrique qui est montré. */
    private static Ligne ligne(Fiche f, ClaudeCvService.DemandeReporting d, Pattern masque) {
        String ext = s(d.extrait()).trim(), cle = cle(ext);
        Texte trouve = cle.isEmpty() ? null : f.textes().stream().filter(t -> cle(masquer(t.contenu(), masque)).contains(cle)).findFirst().orElse(null);
        Texte rubrique = trouve != null ? trouve : f.textes().stream().filter(t -> cle(t.source()).equals(cle(s(d.source())))).findFirst().orElse(null);
        boolean souhait = trouve == null && cle(s(d.source())).contains("souhait") && !f.souhaits().isEmpty();
        String source = souhait ? "Souhaits cochés" : rubrique != null ? rubrique.source() : "";
        String extrait = souhait ? String.join(" ; ", f.souhaits().stream().map(Evaluation::souhaitLabel).toList())
                : trouve != null && !ext.contains("[nom]") ? ext : rubrique != null ? court(rubrique.contenu()) : "";
        return new Ligne(f.evaluationId(), f.nom(), f.fonction(), f.direction(), f.statut(), source, !souhait && rubrique != null && rubrique.hierarchie(), extrait,
                s(d.resume()).trim(), !"CLAIRE".equals(d.certitude()) || extrait.isEmpty());
    }

    /** Sans agent : case cochée en partie V, puis mots du thème (ou de la question libre) dans les textes. */
    static Reponse parMotsCles(String question, Theme theme, List<Fiche> fiches, String avertissement) {
        Theme t = theme != null ? theme : themeDe(question);
        List<String> mots = t != null ? t.mots() : motsDe(question);
        List<Ligne> l = new ArrayList<>();
        for (Fiche f : fiches) {
            if (t != null && t.souhait() != null && f.souhaits().contains(t.souhait()))
                l.add(new Ligne(f.evaluationId(), f.nom(), f.fonction(), f.direction(), f.statut(), "Souhaits cochés", false, Evaluation.souhaitLabel(t.souhait()), "", false));
            for (Texte x : f.textes()) {
                String c = " " + mots(x.contenu());
                boolean oui = t != null && "FORMATION".equals(t.code()) && x.source().startsWith("Besoin de formation") || mots.stream().anyMatch(m -> c.contains(" " + mots(m)));
                if (oui) l.add(new Ligne(f.evaluationId(), f.nom(), f.fonction(), f.direction(), f.statut(), x.source(), x.hierarchie(), court(x.contenu()), "", true));
            }
        }
        long n = l.stream().map(Ligne::evaluationId).distinct().count();
        return new Reponse(question, n == 0 ? "Aucune fiche ne correspond." : n + (n > 1 ? " collaborateurs concernés." : " collaborateur concerné."), trier(l), false, avertissement, fiches.size());
    }
    private static Theme themeDe(String question) {
        String q = " " + mots(question);
        return THEMES.stream().filter(t -> t.mots().stream().anyMatch(m -> q.contains(" " + mots(m)))).findFirst().orElse(null);
    }
    private static final Set<String> MOTS_VIDES = Set.of("quels", "quelles", "sont", "ceux", "celles", "dans", "avec", "pour", "leur", "leurs", "veut", "veulent", "demande", "demandent", "souhaite", "souhaitent", "collaborateurs", "collaborateur", "personnes", "fiches");
    private static List<String> motsDe(String question) {
        return Arrays.stream(cle(question).split("[^\\p{L}0-9]+")).filter(m -> m.length() >= 4 && !MOTS_VIDES.contains(m)).distinct().toList();
    }

    /** Demandes des collaborateurs d'abord, puis propositions de la hiérarchie, par nom. */
    private static List<Ligne> trier(List<Ligne> l) {
        return l.stream().distinct().sorted(Comparator.comparing(Ligne::hierarchie).thenComparing(Ligne::aConfirmer).thenComparing(Ligne::nom)).toList();
    }
    private static String court(String v) { String x = v.replaceAll("\\s+", " ").trim(); return x.length() > 280 ? x.substring(0, 280) + "…" : x; }
    /** Mots séparés par une espace, sans accents ni ponctuation : « d'augmentation » contient « augmentation ». */
    private static String mots(String v) { return cle(v).replaceAll("[^\\p{L}0-9]+", " ").trim(); }
    static String cle(String v) {
        return Normalizer.normalize(s(v).toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('’', '\'').replaceAll("\\s+", " ").trim();
    }
    private static String s(String v) { return v == null ? "" : v; }
}
