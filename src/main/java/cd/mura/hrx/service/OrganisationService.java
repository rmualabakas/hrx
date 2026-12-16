package cd.mura.hrx.service;

import cd.mura.hrx.entity.config.Direction;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.Evaluation;
import cd.mura.hrx.entity.eval.FicheObjectifs;
import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.Year;
import java.util.*;

/**
 * Modifications de l'organisation : N+1, direction et directeur d'un collaborateur.
 * Les fiches encore ouvertes suivent le nouveau N+1 ; celles déjà évaluées, validées ou signées restent telles quelles.
 */
@Stateless
public class OrganisationService {

    private static final List<String> EVAL_OUVERTES = List.of(Evaluation.INITIEE, Evaluation.SOUMISE, Evaluation.RETOURNEE);

    @PersistenceContext(unitName = "PU")
    private EntityManager em;
    @jakarta.ejb.EJB private CircuitDgService circuitDg;

    /** Ce que touche un changement de N+1 pour ce collaborateur. */
    public record Impact(long directs, long branche, long evaluationsOuvertes, long fichesObjectifsOuvertes) implements Serializable { }

    /** Résultat d'un changement appliqué. */
    public record Resultat(boolean n1Change, boolean directionChangee, boolean directeurChange,
                           int evaluationsTransferees, int fichesTransferees, String avant, String apres) implements Serializable { }

    /** Identifiants de tous les collaborateurs situés sous {@code chefId}, à tous les niveaux. */
    public Set<Integer> descendants(int chefId) {
        Map<Integer, List<Integer>> enfants = new HashMap<>();
        for (Object[] r : em.createQuery("select u.id, u.superieurHierarchique.id from Users u where u.statut = 1 and u.superieurHierarchique is not null", Object[].class).getResultList())
            enfants.computeIfAbsent((Integer) r[1], k -> new ArrayList<>()).add((Integer) r[0]);
        Set<Integer> out = new HashSet<>();
        Deque<Integer> pile = new ArrayDeque<>(List.of(chefId));
        while (!pile.isEmpty()) for (Integer e : enfants.getOrDefault(pile.pop(), List.of())) if (out.add(e)) pile.push(e);
        return out;
    }

    public Impact impact(int salarieId) {
        long directs = em.createQuery("select count(u) from Users u where u.statut = 1 and u.superieurHierarchique.id = :id", Long.class)
                .setParameter("id", salarieId).getSingleResult();
        long evals = em.createQuery("select count(e) from Evaluation e where e.salarie.id = :id and e.statut in :st", Long.class)
                .setParameter("id", salarieId).setParameter("st", EVAL_OUVERTES).getSingleResult();
        long fiches = em.createQuery("select count(f) from FicheObjectifs f where f.salarie.id = :id and f.exercice >= :an and f.statut <> :signee", Long.class)
                .setParameter("id", salarieId).setParameter("an", Year.now().getValue()).setParameter("signee", FicheObjectifs.SIGNEE).getSingleResult();
        return new Impact(directs, descendants(salarieId).size(), evals, fiches);
    }

    /**
     * Applique les changements demandés.
     * @param n1Id         nouveau N+1, ou null pour placer le collaborateur en tête de l'organigramme
     * @param directionId  nouvelle direction, ou null
     * @param directeur    vrai s'il dirige sa direction
     * @param transferer   vrai pour confier ses fiches ouvertes au nouveau N+1
     * @throws IllegalArgumentException si le changement créerait une boucle hiérarchique
     */
    /** Met à jour la fonction et la date de prise de fonction ; renvoie la liste des changements (vide si rien n'a changé). */
    public List<String> majPoste(int salarieId, String fonction, Date priseFonction) {
        Users u = em.find(Users.class, salarieId);
        List<String> chg = new java.util.ArrayList<>();
        if (u == null) return chg;
        String f = fonction == null ? "" : fonction.trim();
        if (f.length() > 150) f = f.substring(0, 150);
        String avant = u.getFonction() == null ? "" : u.getFonction().trim();
        if (!f.equals(avant)) { chg.add("fonction : " + (avant.isEmpty() ? "—" : avant) + " → " + (f.isEmpty() ? "—" : f)); u.setFonction(f.isEmpty() ? null : f); }
        java.text.SimpleDateFormat jj = new java.text.SimpleDateFormat("dd/MM/yyyy");
        String pa = u.getPriseFonctionEffective() == null ? "" : jj.format(u.getPriseFonctionEffective()), pn = priseFonction == null ? "" : jj.format(priseFonction);
        if (!pa.equals(pn)) { chg.add("prise de fonction : " + (pa.isEmpty() ? "—" : pa) + " → " + (pn.isEmpty() ? "—" : pn)); u.setDatePriseFonction(priseFonction); }
        if (!chg.isEmpty()) { u.setDateMaj(new Date()); em.flush(); }
        return chg;
    }

    /**
     * Signale ou retire un stagiaire depuis l'organigramme ou Mon équipe. Un stagiaire est évalué en fin de stage, hors campagnes ;
     * la fin du stage vaut début + durée paramétrée (Paramètres > Évaluations). Renvoie le changement, ou null s'il n'y en a pas.
     */
    public String majStage(int salarieId, boolean stagiaire, Date debut, String typeStage) {
        Users u = em.find(Users.class, salarieId);
        if (u == null) return null;
        java.text.SimpleDateFormat jj = new java.text.SimpleDateFormat("dd/MM/yyyy");
        String type = Users.STAGE_ACADEMIQUE.equals(typeStage) || Users.STAGE_PROFESSIONNEL.equals(typeStage) ? typeStage : null;
        if (!stagiaire) {
            if (!u.isStagiaire()) return null;
            u.setTypeContrat(null); u.setDateDebutContrat(null); u.setDateFinContrat(null); u.setDateLimiteContrat(null);
            u.setTypeStage(null); u.setNbProrogations(0); u.setSansPeriodeEssai(false); u.setEvaluable(1);
            u.setDateMaj(new Date()); em.flush();
            return "n'est plus stagiaire (contrat à renseigner par la DCHT)";
        }
        if (debut == null) throw new IllegalArgumentException("Indiquez la date de début du stage : la fin du stage en dépend.");
        String dAvant = u.getDateDebutContrat() == null ? "" : jj.format(u.getDateDebutContrat()), dApres = jj.format(debut);
        boolean nouveau = !u.isStagiaire();
        if (!nouveau && dAvant.equals(dApres) && java.util.Objects.equals(u.getTypeStage(), type)) return null;
        List<String> chg = new java.util.ArrayList<>();
        if (nouveau) {
            chg.add("signalé(e) comme stagiaire, stage du " + dApres);
            u.setTypeContrat(Users.STAGE); u.setNbProrogations(0); u.setDateFinContrat(null); u.setDateLimiteContrat(null);
            u.setSansPeriodeEssai(true); u.setDateFinEssai(null); u.setEvaluable(0);
        } else if (!dAvant.equals(dApres)) {
            chg.add("début du stage : " + (dAvant.isEmpty() ? "—" : dAvant) + " → " + dApres);
            u.setDateFinContrat(null);   // fin recalculée sur la durée paramétrée
        }
        u.setDateDebutContrat(debut);
        if (!java.util.Objects.equals(u.getTypeStage(), type)) {
            if (!nouveau || type != null) chg.add("type de stage : " + (type == null ? "—" : Users.STAGE_ACADEMIQUE.equals(type) ? "académique" : "professionnel"));
            u.setTypeStage(type);
        }
        u.setDateMaj(new Date()); em.flush();
        return String.join(" ; ", chg);
    }

    /** Met à jour le circuit d'évaluation ; renvoie le changement (« circuit d'évaluation : … ») ou null s'il est inchangé. */
    public String majCircuit(int salarieId, String circuit) {
        Users u = em.find(Users.class, salarieId);
        if (u == null) return null;
        Users c = new Users();
        c.setCircuitEvaluation(circuit == null || circuit.isBlank() ? null : circuit);
        if (c.getParcoursLabel() == null) throw new IllegalArgumentException("Circuit d'évaluation impossible : gardez au moins l'étape N+1 ou l'étape Directeur.");
        c.setEtapesCircuit(c.getEtapesCircuit());   // forme normalisée (null = circuit complet)
        String avant = u.getCircuitEvaluation() == null ? "" : u.getCircuitEvaluation(), apres = c.getCircuitEvaluation() == null ? "" : c.getCircuitEvaluation();
        if (avant.equals(apres)) return null;
        u.setCircuitEvaluation(c.getCircuitEvaluation());
        u.setDateMaj(new Date());
        em.flush();
        return "circuit d'évaluation : " + c.getParcoursLabel().toLowerCase();
    }

    public Resultat appliquer(int salarieId, Integer n1Id, Integer directionId, boolean directeur, boolean transferer) {
        Users u = em.find(Users.class, salarieId);
        if (u == null) throw new IllegalArgumentException("Collaborateur introuvable.");
        if (n1Id != null && (n1Id == salarieId || descendants(salarieId).contains(n1Id)))
            throw new IllegalArgumentException("Ce N+1 est déjà rattaché, directement ou non, à " + u.getNomComplet() + " : le changement créerait une boucle.");

        Users ancienN1 = u.getSuperieurHierarchique();
        Direction ancienneDir = u.getDirection();
        Integer ancienN1Id = ancienN1 == null ? null : ancienN1.getId();
        Integer ancienneDirId = ancienneDir == null ? null : ancienneDir.getId();
        String avant = "N+1 : " + (ancienN1 == null ? "aucun" : ancienN1.getNomComplet()) + " · direction : " + (ancienneDir == null ? "aucune" : ancienneDir.getNom());

        Users nouveauN1 = n1Id == null ? null : em.find(Users.class, n1Id);
        Direction nouvelleDir = directionId == null ? null : em.find(Direction.class, directionId);
        boolean n1Change = !Objects.equals(ancienN1Id, n1Id);
        boolean dirChange = !Objects.equals(ancienneDirId, directionId);

        u.setSuperieurHierarchique(nouveauN1);
        u.setDirection(nouvelleDir);
        u.setDateMaj(new Date());

        // directeur : il quitte la tête de son ancienne direction, prend (ou lâche) celle de la nouvelle
        boolean directeurChange = false;
        if (dirChange && ancienneDir != null && ancienneDir.getDirigePar() == salarieId) { ancienneDir.setDirigePar(0); ancienneDir.setDateMaj(LocalDate.now()); directeurChange = true; }
        if (nouvelleDir != null) {
            boolean estDirecteur = nouvelleDir.getDirigePar() == salarieId;
            if (directeur && !estDirecteur) { nouvelleDir.setDirigePar(salarieId); nouvelleDir.setDateMaj(LocalDate.now()); directeurChange = true; }
            else if (!directeur && estDirecteur) { nouvelleDir.setDirigePar(0); nouvelleDir.setDateMaj(LocalDate.now()); directeurChange = true; }
        }

        int evals = 0, fiches = 0;
        if (n1Change && transferer && nouveauN1 != null && (u.etape(Users.ETAPE_N1) || circuitDg.applicable(u, nouveauN1))) {
            evals = em.createQuery("update Evaluation e set e.evaluateur = :n1 where e.salarie.id = :id and e.statut in :st")
                    .setParameter("n1", nouveauN1).setParameter("id", salarieId).setParameter("st", EVAL_OUVERTES).executeUpdate();
        }
        if (n1Change && transferer && nouveauN1 != null) {
            fiches = em.createQuery("update FicheObjectifs f set f.n1 = :n1 where f.salarie.id = :id and f.exercice >= :an and f.statut <> :signee")
                    .setParameter("n1", nouveauN1).setParameter("id", salarieId).setParameter("an", Year.now().getValue())
                    .setParameter("signee", FicheObjectifs.SIGNEE).executeUpdate();
        }
        em.flush();
        String apres = "N+1 : " + (nouveauN1 == null ? "aucun" : nouveauN1.getNomComplet()) + " · direction : " + (nouvelleDir == null ? "aucune" : nouvelleDir.getNom())
                + (directeur && nouvelleDir != null ? " (directeur)" : "");
        return new Resultat(n1Change, dirChange, directeurChange, evals, fiches, avant, apres);
    }
}
