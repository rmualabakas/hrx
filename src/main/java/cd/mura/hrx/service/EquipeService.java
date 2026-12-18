package cd.mura.hrx.service;

import cd.mura.hrx.dao.eval.CampagneDAO;
import cd.mura.hrx.dao.eval.EvaluationDAO;
import cd.mura.hrx.dao.eval.ModeleFicheDAO;
import cd.mura.hrx.dao.eval.ObjectifDAO;
import cd.mura.hrx.entity.config.DemandeEquipe;
import cd.mura.hrx.entity.config.Direction;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.entity.eval.Campagne;
import cd.mura.hrx.entity.eval.Evaluation;
import cd.mura.hrx.entity.eval.FicheObjectifs;
import jakarta.ejb.EJB;
import jakarta.ejb.Stateless;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Constitution des équipes par les utilisateurs eux-mêmes : un utilisateur ajoute un collaborateur à son équipe
 * ou indique son N+1 ; l'autre personne accepte ou refuse. À l'acceptation, le lien hiérarchique est appliqué
 * et, si le collaborateur est éligible, il est intégré automatiquement à la campagne ouverte.
 */
@Stateless
public class EquipeService {

    private static final Logger LOG = Logger.getLogger(EquipeService.class.getName());

    @PersistenceContext(unitName = "PU")
    private EntityManager em;

    @EJB private OrganisationService organisation;
    @EJB private NotificationService notifications;
    @EJB private CampagneDAO campagneDAO;
    @EJB private EvaluationDAO evaluationDAO;
    @EJB private ObjectifDAO objectifDAO;
    @EJB private ModeleFicheDAO modeleFicheDAO;
    @EJB private EvaluationService evaluationService;
    @EJB private PeriodeEssaiService periodeEssai;
    @Inject private AuditService audit;

    /** Issue d'une acceptation : texte de l'intégration automatique à la campagne (null si rien à dire). */
    public record Acceptation(DemandeEquipe demande, String integration) { }

    // ------------------------------------------------------------------ lecture

    /** Comptes actifs correspondant à la recherche (nom, prénom, identifiant, matricule, fonction), hors {@code moiId}. */
    public List<Users> rechercher(String q, int moiId) {
        String t = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        if (t.length() < 2) return List.of();
        return em.createQuery("""
                select u from Users u left join fetch u.direction
                where u.statut = 1 and u.id <> :moi and (lower(concat(coalesce(u.prenom, ''), ' ', coalesce(u.nom, ''))) like :t
                  or lower(concat(coalesce(u.nom, ''), ' ', coalesce(u.prenom, ''))) like :t
                  or lower(coalesce(u.login, '')) like :t or lower(coalesce(u.matricule, '')) like :t or lower(coalesce(u.fonction, '')) like :t)
                order by u.nom, u.prenom""", Users.class)
                .setParameter("moi", moiId).setParameter("t", "%" + t + "%").setMaxResults(15).getResultList();
    }

    /** Direction la plus représentée parmi les collaborateurs directs actifs de ce responsable (hors {@code excluId}) ; null s'il n'y en a pas. */
    public Direction directionEquipe(int chefId, int excluId) {
        List<Direction> l = em.createQuery("""
                select u.direction from Users u where u.superieurHierarchique.id = :c and u.id <> :x and u.statut = 1 and u.direction is not null
                group by u.direction order by count(u) desc""", Direction.class)
                .setParameter("c", chefId).setParameter("x", excluId).setMaxResults(1).getResultList();
        return l.isEmpty() ? null : l.get(0);
    }

    public DemandeEquipe find(int id) { return em.find(DemandeEquipe.class, id); }

    /** Demandes en attente qui me concernent : reçues (à accepter) ou envoyées (en attente de l'autre). */
    public List<DemandeEquipe> enAttente(int userId) {
        return em.createQuery("""
                select d from DemandeEquipe d where d.statut = :s and (d.collaborateur.id = :u or d.n1.id = :u or d.demandeur.id = :u)
                order by d.dateDemande desc""", DemandeEquipe.class)
                .setParameter("s", DemandeEquipe.EN_ATTENTE).setParameter("u", userId).getResultList();
    }

    /** Demandes que je dois accepter ou refuser. */
    public List<DemandeEquipe> aTraiter(int userId) {
        return enAttente(userId).stream().filter(d -> d.getDestinataire().getId() == userId).toList();
    }

    /** Dernières réponses à mes demandes (30 derniers jours), pour l'historique de la page. */
    public List<DemandeEquipe> historique(int userId) {
        Date depuis = new Date(System.currentTimeMillis() - 30L * 24 * 3600 * 1000);
        return em.createQuery("""
                select d from DemandeEquipe d where d.statut <> :s and (d.collaborateur.id = :u or d.n1.id = :u or d.demandeur.id = :u)
                and d.dateReponse >= :depuis order by d.dateReponse desc""", DemandeEquipe.class)
                .setParameter("s", DemandeEquipe.EN_ATTENTE).setParameter("u", userId).setParameter("depuis", depuis)
                .setMaxResults(20).getResultList();
    }

    // ------------------------------------------------------------------ demandes

    /**
     * Crée une demande de rattachement.
     * @param ajouterCollaborateur vrai : {@code autreId} rejoint l'équipe du demandeur ; faux : {@code autreId} devient le N+1 du demandeur
     * @throws EquipeException avec un message lisible si la demande n'a pas de sens
     */
    public DemandeEquipe demander(Users demandeurSession, int autreId, boolean ajouterCollaborateur, String message) {
        return demander(demandeurSession, autreId, ajouterCollaborateur, message, null, null, null);
    }

    /** Moi et tout mon périmètre (collaborateurs directs et indirects actifs) : N+1 possibles pour un collaborateur que j'ajoute. */
    public List<Users> perimetre(int chefId) {
        Set<Integer> ids = organisation.descendants(chefId);
        List<Users> l = new ArrayList<>();
        Users moi = em.find(Users.class, chefId);
        if (moi != null) l.add(moi);
        if (!ids.isEmpty())
            l.addAll(em.createQuery("select u from Users u where u.id in :ids and u.statut = 1 order by u.nom, u.prenom", Users.class).setParameter("ids", ids).getResultList());
        return l;
    }

    /**
     * Variante de l'ajout d'un collaborateur : le N+1 peut proposer l'intitulé de fonction et le sexe,
     * appliqués seulement si le collaborateur accepte.
     */
    public DemandeEquipe demander(Users demandeurSession, int autreId, boolean ajouterCollaborateur, String message, String fonction, String sexe) {
        return demander(demandeurSession, autreId, ajouterCollaborateur, message, fonction, sexe, null);
    }

    /**
     * @param n1CibleId pour un ajout : membre de mon équipe sous lequel placer le collaborateur (null ou moi = directement sous moi)
     */
    public DemandeEquipe demander(Users demandeurSession, int autreId, boolean ajouterCollaborateur, String message, String fonction, String sexe, Integer n1CibleId) {
        return demander(demandeurSession, autreId, ajouterCollaborateur, message, fonction, sexe, n1CibleId, null);
    }

    /** @param directionId pour un ajout : direction proposée au collaborateur (null = inchangée), appliquée à l'acceptation */
    public DemandeEquipe demander(Users demandeurSession, int autreId, boolean ajouterCollaborateur, String message, String fonction, String sexe, Integer n1CibleId, Integer directionId) {
        return demander(demandeurSession, autreId, ajouterCollaborateur, message, fonction, sexe, n1CibleId, directionId, false);
    }

    /** @param essaiDejaFait pour un ajout : l'évaluation de fin de période d'essai a déjà été faite hors HRX (appliqué à l'acceptation) */
    public DemandeEquipe demander(Users demandeurSession, int autreId, boolean ajouterCollaborateur, String message, String fonction, String sexe, Integer n1CibleId, Integer directionId,
                                 boolean essaiDejaFait) {
        Users demandeur = em.find(Users.class, demandeurSession.getId());
        Users autre = em.find(Users.class, autreId);
        if (demandeur == null || autre == null || autre.getStatut() != 1) throw new EquipeException("Cette personne est introuvable ou son compte est désactivé.");
        if (autre.getId() == demandeur.getId()) throw new EquipeException("Vous ne pouvez pas vous choisir vous-même.");
        Users collab = ajouterCollaborateur ? autre : demandeur;
        Users n1 = ajouterCollaborateur ? demandeur : autre;
        if (ajouterCollaborateur && n1CibleId != null && n1CibleId != demandeur.getId()) {
            Users cible = em.find(Users.class, n1CibleId);
            if (cible == null || cible.getStatut() != 1 || !organisation.descendants(demandeur.getId()).contains(cible.getId()))
                throw new EquipeException("Vous ne pouvez placer un collaborateur que sous vous-même ou sous un membre de votre équipe.");
            if (cible.getId() == collab.getId()) throw new EquipeException(collab.getNomComplet() + " ne peut pas être son propre N+1.");
            n1 = cible;
        }

        if (collab.getSuperieurHierarchique() != null && collab.getSuperieurHierarchique().getId() == n1.getId())
            throw new EquipeException(ajouterCollaborateur ? collab.getNomComplet() + " est déjà rattaché(e) à " + (n1.getId() == demandeur.getId() ? "vous." : n1.getNomComplet() + ".")
                                                                     : n1.getNomComplet() + " est déjà votre N+1.");
        if (organisation.descendants(collab.getId()).contains(n1.getId()))
            throw new EquipeException(ajouterCollaborateur
                    ? collab.getNomComplet() + " est au-dessus de " + (n1.getId() == demandeur.getId() ? "vous" : n1.getNomComplet()) + " dans l'organigramme : ce rattachement créerait une boucle."
                    : n1.getNomComplet() + " fait partie de votre équipe (directement ou non) : il ne peut pas être votre N+1.");
        List<DemandeEquipe> deja = em.createQuery("select d from DemandeEquipe d where d.statut = :s and d.collaborateur.id = :c", DemandeEquipe.class)
                .setParameter("s", DemandeEquipe.EN_ATTENTE).setParameter("c", collab.getId()).getResultList();
        for (DemandeEquipe d : deja) {
            if (d.getN1().getId() == n1.getId()) throw new EquipeException("Une demande identique est déjà en attente de validation.");
            throw new EquipeException(ajouterCollaborateur
                    ? collab.getNomComplet() + " a déjà une demande de rattachement en attente (vers " + d.getN1().getNomComplet() + "). Elle doit d'abord être acceptée, refusée ou annulée."
                    : "Vous avez déjà une demande en attente pour votre N+1 (" + d.getN1().getNomComplet() + "). Annulez-la d'abord si vous vous êtes trompé.");
        }

        DemandeEquipe d = new DemandeEquipe();
        d.setDemandeur(demandeur);
        d.setCollaborateur(collab);
        d.setN1(n1);
        d.setAncienN1(collab.getSuperieurHierarchique());
        if (ajouterCollaborateur) {
            String f = fonction == null ? "" : fonction.trim();
            if (!f.isEmpty() && !f.equals(collab.getFonction())) d.setFonctionProposee(f.substring(0, Math.min(150, f.length())));
            if ((Users.MASCULIN.equals(sexe) || Users.FEMININ.equals(sexe)) && !sexe.equals(collab.getSexe())) d.setSexePropose(sexe);
            if (directionId != null && (collab.getDirection() == null || collab.getDirection().getId() != directionId)) {
                Direction dp = em.find(Direction.class, directionId);
                if (dp == null) throw new EquipeException("La direction choisie est introuvable.");
                d.setDirectionProposee(dp);
            }
            d.setEssaiDejaEvalue(essaiDejaFait && !collab.isEssaiDejaEvalue() && PeriodeEssaiService.essaiDejaFaitProposable(collab));
        }
        d.setMessage(message == null || message.isBlank() ? null : message.trim().substring(0, Math.min(500, message.trim().length())));
        em.persist(d);
        em.flush();
        audit.created("Équipe", "DemandeEquipe", d.getId(), !ajouterCollaborateur ? "Déclaration du N+1" : d.isPourUnAutre() ? "Demande d'ajout à l'équipe, sous " + n1.getNomComplet() : "Demande d'ajout à l'équipe",
                collab.getNomComplet() + " → N+1 : " + n1.getNomComplet());
        try { notifications.demandeEquipe(d); } catch (Exception e) { LOG.log(Level.WARNING, "Notification de demande d'équipe non envoyée", e); }
        return d;
    }

    // ------------------------------------------------------------------ modification directe

    /**
     * Le responsable modifie directement un membre de son équipe (direct ou indirect) : fonction, sexe et N+1 au sein de son équipe.
     * Pas de demande d'acceptation : c'est une réorganisation sous sa propre responsabilité. Le collaborateur et les N+1 concernés sont prévenus.
     * @param n1Id nouveau N+1 (moi ou un membre de mon équipe) ; null = moi
     * @return résumé des changements (vide si rien n'a changé)
     */
    public List<String> modifierMembre(Users acteurSession, int collabId, String fonction, String sexe, Date priseFonction, Integer n1Id, String circuit) {
        return modifierMembre(acteurSession, collabId, fonction, sexe, priseFonction, n1Id, circuit, null, false);
    }

    /** @param directionId nouvelle direction ; pris en compte seulement si {@code changerDirection} (null = aucune direction) */
    public List<String> modifierMembre(Users acteurSession, int collabId, String fonction, String sexe, Date priseFonction, Integer n1Id, String circuit,
                                       Integer directionId, boolean changerDirection) {
        Users acteur = em.find(Users.class, acteurSession.getId());
        Users collab = em.find(Users.class, collabId);
        if (acteur == null || collab == null || collab.getStatut() != 1) throw new EquipeException("Ce collaborateur est introuvable ou son compte est désactivé.");
        Set<Integer> equipe = organisation.descendants(acteur.getId());
        if (!equipe.contains(collab.getId())) throw new EquipeException(collab.getNomComplet() + " ne fait pas partie de votre équipe.");
        int cibleId = n1Id == null ? acteur.getId() : n1Id;
        Users cible = em.find(Users.class, cibleId);
        if (cible == null || cible.getStatut() != 1 || (cibleId != acteur.getId() && !equipe.contains(cibleId)))
            throw new EquipeException("Le nouveau N+1 doit être vous-même ou un membre de votre équipe.");
        if (cibleId == collab.getId() || organisation.descendants(collab.getId()).contains(cibleId))
            throw new EquipeException(cible.getNomComplet() + " fait partie de l'équipe de " + collab.getNomComplet() + " : ce rattachement créerait une boucle.");

        Users ancienN1 = collab.getSuperieurHierarchique();
        boolean n1Change = ancienN1 == null || ancienN1.getId() != cibleId;
        if (n1Change && !em.createQuery("select d from DemandeEquipe d where d.statut = :s and d.collaborateur.id = :c", DemandeEquipe.class)
                .setParameter("s", DemandeEquipe.EN_ATTENTE).setParameter("c", collab.getId()).getResultList().isEmpty())
            throw new EquipeException(collab.getNomComplet() + " a une demande de rattachement en attente. Elle doit d'abord être acceptée, refusée ou annulée.");

        List<String> chg = new ArrayList<>();
        String f = fonction == null ? "" : fonction.trim();
        if (f.length() > 150) f = f.substring(0, 150);
        String fAvant = collab.getFonction() == null ? "" : collab.getFonction().trim();
        if (!f.equals(fAvant)) { chg.add("Fonction : " + (fAvant.isEmpty() ? "—" : fAvant) + " → " + (f.isEmpty() ? "—" : f)); collab.setFonction(f.isEmpty() ? null : f); }
        if ((Users.MASCULIN.equals(sexe) || Users.FEMININ.equals(sexe)) && !sexe.equals(collab.getSexe())) {
            chg.add("Sexe : " + (Users.FEMININ.equals(sexe) ? "Femme" : "Homme")); collab.setSexe(sexe);
        }
        java.text.SimpleDateFormat jj = new java.text.SimpleDateFormat("dd/MM/yyyy");
        String pfAvant = collab.getPriseFonctionEffective() == null ? "" : jj.format(collab.getPriseFonctionEffective());
        String pfApres = priseFonction == null ? "" : jj.format(priseFonction);
        if (!pfAvant.equals(pfApres)) {
            if (priseFonction != null && priseFonction.after(new Date(System.currentTimeMillis() + 366L * 86400000L)))
                throw new EquipeException("La date de prise de fonction ne peut pas être fixée à plus d'un an.");
            chg.add("Date de prise de fonction : " + (pfAvant.isEmpty() ? "—" : pfAvant) + " → " + (pfApres.isEmpty() ? "—" : pfApres));
            collab.setDatePriseFonction(priseFonction);
        }
        Users c = new Users(); c.setCircuitEvaluation(circuit == null || circuit.isBlank() ? null : circuit);
        if (c.getParcoursLabel() == null) throw new EquipeException("Circuit d'évaluation impossible : gardez au moins l'étape N+1 ou l'étape Directeur.");
        c.setEtapesCircuit(c.getEtapesCircuit());   // forme normalisée (null = circuit complet)
        String cAvant = collab.getCircuitEvaluation() == null ? "" : collab.getCircuitEvaluation(), cApres = c.getCircuitEvaluation() == null ? "" : c.getCircuitEvaluation();
        boolean circuitChange = !cAvant.equals(cApres);
        if (circuitChange) { collab.setCircuitEvaluation(c.getCircuitEvaluation()); chg.add("Circuit d'évaluation : " + c.getParcoursLabel().toLowerCase()); }
        if (!chg.isEmpty()) collab.setDateMaj(new Date());
        Users ancien = ancienN1 == null ? null : em.find(Users.class, ancienN1.getId());
        Direction dirAvant = collab.getDirection();
        Direction dirApres = dirAvant;
        if (changerDirection) {
            dirApres = directionId == null ? null : em.find(Direction.class, directionId);
            if (directionId != null && dirApres == null) throw new EquipeException("La direction choisie est introuvable.");
        }
        boolean dirChange = !java.util.Objects.equals(dirAvant == null ? null : dirAvant.getId(), dirApres == null ? null : dirApres.getId());
        if (dirChange) chg.add("Direction : " + (dirAvant == null ? "—" : dirAvant.getNom()) + " → " + (dirApres == null ? "—" : dirApres.getNom()));
        if (n1Change || dirChange) {
            appliquerN1(collab, cibleId, dirApres);
            if (n1Change) chg.add("N+1 : " + (ancien == null ? "aucun" : ancien.getNomComplet()) + " → " + cible.getNomComplet());
        }
        if (chg.isEmpty()) return chg;
        em.flush();
        audit.updated("Équipe", "Users", collab.getId(), "Membre de l'équipe modifié par " + acteur.getNomComplet(), collab.getNomComplet() + "\n" + String.join("\n", chg));
        try { notifications.membreEquipeModifie(collab, acteur, chg, n1Change ? cible : ancien, ancien); } catch (Exception e) { LOG.log(Level.WARNING, "Notification de modification d'équipe non envoyée", e); }
        if (circuitChange) try { evaluationService.appliquerCircuit(collab.getId()); } catch (Exception e) { LOG.log(Level.WARNING, "Circuit non appliqué aux fiches en cours", e); }
        if (n1Change) integrerSiEligible(collab.getId());
        return chg;
    }

    /** Le responsable retire un membre de son équipe : le collaborateur n'a plus de N+1 (il pourra en indiquer un). Son équipe le suit. */
    public void retirerMembre(Users acteurSession, int collabId) {
        Users acteur = em.find(Users.class, acteurSession.getId());
        Users collab = em.find(Users.class, collabId);
        if (acteur == null || collab == null) throw new EquipeException("Ce collaborateur est introuvable.");
        if (!organisation.descendants(acteur.getId()).contains(collab.getId())) throw new EquipeException(collab.getNomComplet() + " ne fait pas partie de votre équipe.");
        Users ancien = collab.getSuperieurHierarchique() == null ? null : em.find(Users.class, collab.getSuperieurHierarchique().getId());
        appliquerN1(collab, null);
        em.flush();
        audit.updated("Équipe", "Users", collab.getId(), "Retiré(e) de l'équipe par " + acteur.getNomComplet(), collab.getNomComplet() + " : N+1 " + (ancien == null ? "aucun" : ancien.getNomComplet()) + " → aucun");
        try { notifications.membreEquipeModifie(collab, acteur, List.of("Vous n'avez plus de N+1 dans HRX (précédemment : " + (ancien == null ? "aucun" : ancien.getNomComplet()) + "). Indiquez votre N+1 depuis « Mon équipe et mon N+1 »."), null, ancien); }
        catch (Exception e) { LOG.log(Level.WARNING, "Notification de retrait d'équipe non envoyée", e); }
    }

    private void appliquerN1(Users collab, Integer n1Id) { appliquerN1(collab, n1Id, collab.getDirection()); }

    private void appliquerN1(Users collab, Integer n1Id, Direction dir) {
        boolean directeur = dir != null && dir.getDirigePar() == collab.getId();
        try {
            organisation.appliquer(collab.getId(), n1Id, dir == null ? null : dir.getId(), directeur, true);
        } catch (jakarta.ejb.EJBException ex) {
            Throwable c = ex;
            while (c.getCause() != null && c != c.getCause()) c = c.getCause();
            if (c instanceof IllegalArgumentException || c instanceof IllegalStateException) throw new EquipeException(c.getMessage());
            throw ex;
        }
    }

    /** Accepte la demande : le N+1 est appliqué, les fiches ouvertes suivent, puis intégration automatique à la campagne si éligible. */
    public Acceptation accepter(int demandeId, Users acteur) {
        DemandeEquipe d = em.find(DemandeEquipe.class, demandeId);
        verifierDestinataire(d, acteur);
        Users collab = em.find(Users.class, d.getCollaborateur().getId());
        Users n1 = em.find(Users.class, d.getN1().getId());
        if (n1 == null || n1.getStatut() != 1 || collab == null || collab.getStatut() != 1)
            throw new EquipeException("L'un des deux comptes a été désactivé entre-temps : la demande ne peut plus être acceptée.");
        Users ancien = collab.getSuperieurHierarchique();
        List<String> profil = new ArrayList<>();
        if (d.isFonctionChangee()) { profil.add("fonction : " + (collab.getFonction() == null ? "—" : collab.getFonction()) + " → " + d.getFonctionProposee()); collab.setFonction(d.getFonctionProposee()); }
        if (d.isSexeChange()) { profil.add("sexe : " + d.getSexeProposeLabel()); collab.setSexe(d.getSexePropose()); }
        Direction dir = collab.getDirection();
        if (d.isDirectionChangee()) {
            profil.add("direction : " + (dir == null ? "—" : dir.getNom()) + " → " + d.getDirectionProposee().getNom());
            dir = em.find(Direction.class, d.getDirectionProposee().getId());
        }
        List<String> dirAuto = new ArrayList<>();
        // sans direction : le collaborateur prend celle de son N+1, à défaut celle de l'équipe qu'il rejoint
        if (dir == null) {
            Direction auto = n1.getDirection() != null ? n1.getDirection() : directionEquipe(n1.getId(), collab.getId());
            if (auto != null) {
                dir = em.find(Direction.class, auto.getId());
                profil.add("direction : — → " + dir.getNom() + (n1.getDirection() != null ? " (celle du N+1)" : " (celle de l'équipe)"));
                dirAuto.add(collab.getNomComplet() + " rejoint la direction « " + dir.getNom() + " ».");
            }
        }
        if (!profil.isEmpty()) collab.setDateMaj(new Date());
        boolean directeur = dir != null && dir.getDirigePar() == collab.getId();
        OrganisationService.Resultat r;
        try {
            r = organisation.appliquer(collab.getId(), n1.getId(), dir == null ? null : dir.getId(), directeur, true);
        } catch (jakarta.ejb.EJBException ex) {
            // refus métier d'OrganisationService (boucle hiérarchique, compte introuvable) : message lisible à l'écran
            Throwable c = ex;
            while (c.getCause() != null && c != c.getCause()) c = c.getCause();
            if (c instanceof IllegalArgumentException || c instanceof IllegalStateException) throw new EquipeException(c.getMessage());
            throw ex;
        }

        if (d.isEssaiDejaEvalue()) {
            String essai = periodeEssai.majEssaiDejaFait(collab.getId(), true);
            if (essai != null) profil.add(essai);
        }
        // un N+1 sans direction prend celle du collaborateur, à défaut celle de son équipe
        if (n1.getDirection() == null) {
            Direction auto = dir != null ? dir : directionEquipe(n1.getId(), -1);
            if (auto != null) {
                n1.setDirection(em.find(Direction.class, auto.getId()));
                n1.setDateMaj(new Date());
                profil.add("direction du N+1 (" + n1.getNomComplet() + ") : — → " + auto.getNom());
                dirAuto.add(n1.getNomComplet() + " rejoint la direction « " + auto.getNom() + " ».");
            }
        }
        d.setStatut(DemandeEquipe.ACCEPTEE);
        d.setDateReponse(new Date());
        d.setAncienN1(ancien);
        // d'autres demandes en attente pour ce collaborateur n'ont plus d'objet
        for (DemandeEquipe autre : em.createQuery("select x from DemandeEquipe x where x.statut = :s and x.collaborateur.id = :c and x.id <> :id", DemandeEquipe.class)
                .setParameter("s", DemandeEquipe.EN_ATTENTE).setParameter("c", collab.getId()).setParameter("id", d.getId()).getResultList()) {
            autre.setStatut(DemandeEquipe.ANNULEE); autre.setDateReponse(new Date());
            autre.setMotifRefus("Annulée automatiquement : " + collab.getNomComplet() + " a été rattaché(e) à " + n1.getNomComplet() + ".");
        }
        em.flush();
        audit.updated("Équipe", "DemandeEquipe", d.getId(), "Rattachement hiérarchique accepté", r.avant() + "\n→ " + r.apres()
                + (profil.isEmpty() ? "" : "\nProfil mis à jour : " + String.join(", ", profil))
                + (r.evaluationsTransferees() + r.fichesTransferees() > 0 ? "\nFiches transférées au nouveau N+1 : " + r.evaluationsTransferees() + " évaluation(s), " + r.fichesTransferees() + " fiche(s) d'objectifs" : ""));
        try { notifications.demandeEquipeRepondue(d); } catch (Exception e) { LOG.log(Level.WARNING, "Notification de réponse non envoyée", e); }
        String integration = integrerSiEligible(collab.getId());
        if (!dirAuto.isEmpty()) integration = String.join(" ", dirAuto) + (integration == null ? "" : " " + integration);
        return new Acceptation(d, integration);
    }

    public DemandeEquipe refuser(int demandeId, Users acteur, String motif) {
        DemandeEquipe d = em.find(DemandeEquipe.class, demandeId);
        verifierDestinataire(d, acteur);
        d.setStatut(DemandeEquipe.REFUSEE);
        d.setDateReponse(new Date());
        d.setMotifRefus(motif == null || motif.isBlank() ? null : motif.trim().substring(0, Math.min(500, motif.trim().length())));
        em.flush();
        audit.updated("Équipe", "DemandeEquipe", d.getId(), "Rattachement hiérarchique refusé",
                d.getCollaborateur().getNomComplet() + " → N+1 : " + d.getN1().getNomComplet() + (d.getMotifRefus() == null ? "" : "\nMotif : " + d.getMotifRefus()));
        try { notifications.demandeEquipeRepondue(d); } catch (Exception e) { LOG.log(Level.WARNING, "Notification de refus non envoyée", e); }
        return d;
    }

    /** Le demandeur retire sa demande tant qu'elle n'a pas reçu de réponse. */
    public void annuler(int demandeId, Users acteur) {
        DemandeEquipe d = em.find(DemandeEquipe.class, demandeId);
        if (d == null || !d.isEnAttente()) throw new EquipeException("Cette demande a déjà reçu une réponse.");
        if (d.getDemandeur().getId() != acteur.getId()) throw new EquipeException("Seul l'auteur de la demande peut l'annuler.");
        d.setStatut(DemandeEquipe.ANNULEE);
        d.setDateReponse(new Date());
        em.flush();
        audit.updated("Équipe", "DemandeEquipe", d.getId(), "Demande de rattachement annulée par son auteur",
                d.getCollaborateur().getNomComplet() + " → N+1 : " + d.getN1().getNomComplet());
    }

    private static void verifierDestinataire(DemandeEquipe d, Users acteur) {
        if (d == null || !d.isEnAttente()) throw new EquipeException("Cette demande n'est plus en attente : elle a déjà été traitée ou annulée.");
        if (acteur == null || d.getDestinataire().getId() != acteur.getId()) throw new EquipeException("Seule la personne sollicitée peut répondre à cette demande.");
    }

    // ------------------------------------------------------------------ population évaluable

    /**
     * Intègre le collaborateur à la campagne ouverte s'il est éligible : compte actif et évaluable, rattaché à un N+1,
     * hors période d'essai, fiche d'objectifs de l'exercice signée par les deux parties, pas encore intégré.
     * @return phrase décrivant ce qui a été fait ou ce qui manque, ou null s'il n'y a pas de campagne ouverte
     */
    public String integrerSiEligible(int salarieId) {
        Campagne c = campagneDAO.findOuverte();
        if (c == null) return null;
        Users u = em.find(Users.class, salarieId);
        if (u == null || u.getStatut() != 1) return null;
        String nom = u.getNomComplet();
        if (u.getSuperieurHierarchique() == null) return null;
        if (evaluationDAO.findByCampagneEtSalarie(c.getId(), u.getId()) != null) return nom + " fait déjà partie de la campagne « " + c.getLibelle() + " ».";
        if (u.getEvaluable() != 1) return nom + " n'est pas intégré(e) à la campagne : son compte est marqué non évaluable.";
        if (evaluationService.essaiNonClos(u.getId()) || PeriodeEssaiService.enEssai(u, PeriodeEssaiService.reference(c), periodeEssai.dureeMois()))
            return nom + " n'est pas intégré(e) à la campagne : il (elle) est en période d'essai.";
        if (periodeEssai.essaiDu(u.getId()))
            return nom + " n'est pas intégré(e) à la campagne : son évaluation de fin de période d'essai est attendue.";
        FicheObjectifs f = objectifDAO.findFiche(u.getId(), c.getExercice());
        if (f == null || !f.isSignee())
            return nom + " sera intégré(e) automatiquement à la campagne « " + c.getLibelle() + " » dès que sa fiche d'objectifs " + c.getExercice() + " sera signée.";
        try {
            Users n1 = u.getSuperieurHierarchique();
            Evaluation e = evaluationService.initier(c, u, n1, modeleFicheDAO.pourCampagne(c, u), f);
            audit.created("Évaluations", "Evaluation", e.getId(), "Intégration automatique à la campagne", nom + " : " + c.getLibelle());
            try { notifications.ficheInitiee(evaluationService.charger(e.getId())); } catch (Exception ex) { LOG.log(Level.WARNING, "Notification d'intégration non envoyée", ex); }
            return nom + " est intégré(e) automatiquement à la campagne « " + c.getLibelle() + " » : il (elle) peut remplir son auto-évaluation.";
        } catch (RuntimeException ex) {
            LOG.log(Level.INFO, "Intégration automatique impossible pour " + nom, ex);
            return nom + " n'a pas pu être intégré(e) automatiquement : " + ex.getMessage();
        }
    }

    /** Retire un collaborateur de la campagne : seulement par son N+1 direct, et tant que la fiche n'a pas été soumise. */
    public void retirerDeCampagne(int evaluationId, Users acteur) {
        Evaluation e = em.find(Evaluation.class, evaluationId);
        if (e == null) throw new EquipeException("Fiche introuvable.");
        Users s = em.find(Users.class, e.getSalarie().getId());
        if (acteur == null || s.getSuperieurHierarchique() == null || s.getSuperieurHierarchique().getId() != acteur.getId())
            throw new EquipeException("Seul le N+1 direct peut retirer ce collaborateur de la campagne.");
        if (!Evaluation.INITIEE.equals(e.getStatut()) || e.getDateSoumission() != null)
            throw new EquipeException("L'auto-évaluation a déjà été soumise : la fiche ne peut plus être retirée de la campagne.");
        String detail = s.getNomComplet() + " : " + e.getCampagne().getLibelle();
        em.remove(e);
        em.flush();
        audit.deleted("Évaluations", "Evaluation", evaluationId, "Retrait de la campagne par le N+1", detail);
    }
}
