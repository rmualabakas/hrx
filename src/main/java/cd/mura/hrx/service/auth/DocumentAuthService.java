package cd.mura.hrx.service.auth;

import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.*;
import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Sceau d'authentification des fiches RH exportées (évaluation MAF 159, objectifs MAF 066, période d'essai MAF 070).
 * <p>
 * À chaque export, la fiche reçoit un code unique, imprimé en pied de page, à saisir dans la page
 * « Vérifier un document ». On enregistre un résumé lisible des données clés et une empreinte SHA-256 du contenu
 * détaillé de la fiche, relus depuis la base. La vérification recalcule l'empreinte sur l'état actuel : le document
 * présenté est authentique et à jour, authentique mais dépassé (la fiche a changé depuis), ou inconnu.
 */
@Stateless
public class DocumentAuthService implements Serializable {

    /** Alphabet sans caractères ambigus (ni 0/O, ni 1/I/L). */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    @PersistenceContext(unitName = "PU")
    private EntityManager em;

    /** Résultat d'une vérification. */
    public enum Etat { AUTHENTIQUE, PERIME, INCONNU }

    public record Verification(Etat etat, DocumentAuthentifie document, String emisParNom, List<String> resumeEmission, List<String> resumeActuel, boolean ficheSupprimee) implements Serializable { }

    /** Contenu d'une fiche servant au sceau : titre, salarié, données clés lisibles et détail complet (empreinte). */
    private record Contenu(String titre, Users salarie, List<String> resume, String detail) { }

    // ------------------------------------------------------------------ émission

    /** Enregistre l'émission d'une fiche exportée et renvoie le sceau à apposer (code, date d'émission). */
    public Sceau emettre(String type, int refId, String format, Users emetteur) {
        Contenu c = contenu(type, refId);
        if (c == null) throw new IllegalArgumentException("Fiche introuvable : " + type + " " + refId);
        DocumentAuthentifie d = new DocumentAuthentifie();
        d.setCode(nouveauCode());
        d.setType(type); d.setRefId(refId); d.setFormat(format);
        if (c.salarie() != null) { d.setSalarieId(c.salarie().getId()); d.setSalarieNom(c.salarie().getNomComplet()); }
        d.setTitre(tronquer(c.titre(), 250));
        d.setResume(String.join("\n", c.resume()));
        d.setEmpreinte(sha256(c.detail()));
        if (emetteur != null) d.setEmisPar(em.getReference(Users.class, emetteur.getId()));
        em.persist(d);
        return new Sceau(d.getCode(), d.getDateEmission());
    }

    // ------------------------------------------------------------------ vérification

    /** Vérifie un code saisi ou scanné ; null si le code est vide. */
    public Verification verifier(String saisie) {
        String code = normaliser(saisie);
        if (code == null) return null;
        List<DocumentAuthentifie> l = em.createQuery("select d from DocumentAuthentifie d left join fetch d.emisPar where d.code = :c", DocumentAuthentifie.class)
                .setParameter("c", code).getResultList();
        if (l.isEmpty()) return new Verification(Etat.INCONNU, null, null, List.of(), List.of(), false);
        DocumentAuthentifie d = l.get(0);
        d.setNbVerifications(d.getNbVerifications() + 1);
        d.setDerniereVerification(new Date());
        Contenu actuel = contenu(d.getType(), d.getRefId());
        List<String> emission = d.getResume() == null || d.getResume().isBlank() ? List.of() : List.of(d.getResume().split("\n"));
        String emisPar = d.getEmisPar() == null ? null : d.getEmisPar().getNomComplet();
        if (actuel == null) return new Verification(Etat.PERIME, d, emisPar, emission, List.of(), true);
        Etat etat = sha256(actuel.detail()).equals(d.getEmpreinte()) ? Etat.AUTHENTIQUE : Etat.PERIME;
        return new Verification(etat, d, emisPar, emission, actuel.resume(), false);
    }

    /** Met en forme une saisie libre (minuscules, espaces, tirets oubliés) au format HRX-XXXX-XXXX ; null si impossible. */
    public static String normaliser(String saisie) {
        if (saisie == null) return null;
        String s = saisie.trim();
        int i = s.indexOf("c=");                       // lien de vérification collé tel quel (…/ui/verifier?c=CODE)
        if (i >= 0) s = s.substring(i + 2);
        s = s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (s.startsWith("HRX")) s = s.substring(3);
        if (s.length() != 8) return s.isEmpty() ? null : "HRX-" + s;   // longueur inattendue : laissé tel quel, sera « inconnu »
        return "HRX-" + s.substring(0, 4) + "-" + s.substring(4);
    }

    // ------------------------------------------------------------------ contenu des fiches

    private Contenu contenu(String type, int refId) {
        return switch (type) {
            case DocumentAuthentifie.EVALUATION -> { Evaluation e = em.find(Evaluation.class, refId); yield e == null ? null : contenu(e); }
            case DocumentAuthentifie.OBJECTIFS -> { FicheObjectifs f = em.find(FicheObjectifs.class, refId); yield f == null ? null : contenu(f); }
            case DocumentAuthentifie.ESSAI -> { EvaluationEssai e = em.find(EvaluationEssai.class, refId); yield e == null ? null : contenu(e); }
            default -> null;
        };
    }

    private Contenu contenu(Evaluation e) {
        List<String> r = new ArrayList<>();
        r.add("Statut : " + e.getStatutLabel());
        if (e.getNoteGlobale() != null) r.add("Note globale : " + nombre(e.getNoteGlobale()) + "/20" + (e.getAppreciation() == null ? "" : " (" + e.getAppreciation() + ")"));
        if (e.getScoreObjectifs() != null) r.add("Taux de réalisation des objectifs : " + nombre(e.getScoreObjectifs()) + " %");
        r.add("Objectifs évalués : " + e.getObjectifs().size());
        if (e.getDateValidation() != null) r.add("Validée le : " + date(e.getDateValidation()));
        StringBuilder d = new StringBuilder(String.join("\n", r));
        champ(d, e.getNiveauAtteinte(), e.getCommentaireEvaluateur(), e.getPropositions(), e.getVisaN2(), e.getAvisDirecteur(), e.getCommentaireDcht(),
                e.getCommentaireSalarie(), e.getSouhaitSalarie(), e.getDemandesAValider(), e.getAutresPropositions());
        e.getObjectifs().stream().sorted(Comparator.comparingInt(ObjectifEvaluation::getId)).forEach(o ->
                champ(d, "OBJ" + o.getId(), o.getObjectif() == null ? null : o.getObjectif().getLibelle(), String.valueOf(o.getRealisationSalarie()), String.valueOf(o.isNonApplicableSalarie()),
                        String.valueOf(o.getRealisationN1()), String.valueOf(o.isNonApplicableN1()), o.getCommentaireSalarie(), o.getCommentaireN1()));
        e.getCriteres().stream().sorted(Comparator.comparingInt(EvaluationCritere::getId)).forEach(c ->
                champ(d, "CRI" + c.getId(), c.getAutoNiveau(), c.getNiveau(), c.getCommentaire(), c.getAxesAmelioration()));
        String titre = "Fiche d'évaluation individuelle (MAF 159) — " + e.getCampagne().getTypeLabel() + " " + e.getCampagne().getExercice();
        return new Contenu(titre, e.getSalarie(), r, d.toString());
    }

    private Contenu contenu(FicheObjectifs f) {
        List<String> r = new ArrayList<>();
        r.add("Statut : " + (FicheObjectifs.SIGNEE.equals(f.getStatut()) ? "Signée" : "En cours de fixation"));
        r.add("Objectifs : " + f.getObjectifs().size());
        if (f.getDateSignatureSalarie() != null) r.add("Signée par le salarié le : " + date(f.getDateSignatureSalarie()));
        if (f.getDateSignatureN1() != null) r.add("Signée par le N+1 le : " + date(f.getDateSignatureN1()) + (f.getSignataireN1() == null ? "" : " (" + f.getSignataireN1().getNomComplet() + ")"));
        StringBuilder d = new StringBuilder(String.join("\n", r));
        champ(d, f.getMission(), f.getMotif(), String.valueOf(f.getDateEffet()));
        f.getObjectifs().stream().sorted(Comparator.comparingInt(Objectif::getId)).forEach(o ->
                champ(d, "OBJ" + o.getId(), o.getLibelle(), o.getActivite(), o.getIndicateur(), o.getCible(), String.valueOf(o.getPoids()), o.getStatut()));
        String titre = "Fiche de fixation des objectifs (MAF 066) — exercice " + f.getExercice();
        return new Contenu(titre, f.getSalarie(), r, d.toString());
    }

    private Contenu contenu(EvaluationEssai e) {
        List<String> r = new ArrayList<>();
        r.add("Type : " + e.getTypeLabel());
        r.add("Statut : " + e.getStatutLabel());
        if (e.getDecision() != null) r.add("Décision : " + e.getDecisionLabel());
        if (e.getEvaluateur() != null) r.add("Évaluateur : " + e.getEvaluateur().getNomComplet());
        if (e.getEcheance() != null) r.add("Échéance : " + e.getEcheance().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        StringBuilder d = new StringBuilder(String.join("\n", r));
        champ(d, e.getPointsForts(), e.getAxesAmelioration(), e.getCommentaireEvaluateur(), e.getCommentaireSalarie(), e.getCommentaireDcht(),
                e.getMotifDecision(), String.valueOf(e.getProlongationMois()), String.valueOf(e.getNouvelleEcheance()), e.getAvisDirecteur(), e.getVisaN2());
        e.getCriteres().stream().sorted(Comparator.comparingInt(EvaluationEssaiCritere::getId)).forEach(c ->
                champ(d, "CRI" + c.getId(), c.getLibelle(), c.getNiveau(), c.getCommentaire()));
        String titre = "Fiche d'évaluation " + (e.isFinStage() ? "de stage" : "de fin de période d'essai / contrat") + " (MAF 070)";
        return new Contenu(titre, e.getSalarie(), r, d.toString());
    }

    // ------------------------------------------------------------------ outils

    private String nouveauCode() {
        for (int essai = 0; essai < 10; essai++) {
            StringBuilder b = new StringBuilder("HRX-");
            for (int i = 0; i < 8; i++) { if (i == 4) b.append('-'); b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length()))); }
            String code = b.toString();
            Long n = em.createQuery("select count(d) from DocumentAuthentifie d where d.code = :c", Long.class).setParameter("c", code).getSingleResult();
            if (n == 0) return code;
        }
        throw new IllegalStateException("Impossible de générer un code d'authentification unique");
    }

    private static void champ(StringBuilder d, String... valeurs) { for (String v : valeurs) d.append('\u001F').append(v == null ? "" : v.trim()); }

    private static String sha256(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    private static String nombre(Double v) { return v == Math.rint(v) ? String.valueOf(v.longValue()) : String.valueOf(v).replace('.', ','); }
    private static String date(Date d) { return new SimpleDateFormat("dd/MM/yyyy").format(d); }
    private static String tronquer(String s, int n) { return s.length() <= n ? s : s.substring(0, n); }
}
