package cd.mura.hrx.service;

import jakarta.ejb.ApplicationException;

/**
 * Refus métier d'une opération d'équipe (déjà rattaché, boucle, demande déjà en attente, droits…).
 * Exception applicative : le conteneur EJB la transmet telle quelle à l'écran (sans l'envelopper dans une EJBException)
 * et annule la transaction, pour que son message soit affiché à l'utilisateur au lieu de la page d'incident.
 */
@ApplicationException(rollback = true)
public class EquipeException extends RuntimeException {
    public EquipeException(String message) { super(message); }
}
