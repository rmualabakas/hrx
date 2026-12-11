package cd.mura.hrx.bean.eval;

import cd.mura.hrx.entity.eval.DocumentAuthentifie;
import cd.mura.hrx.service.AuditService;
import cd.mura.hrx.service.auth.DocumentAuthService;
import cd.mura.hrx.service.auth.DocumentAuthService.Etat;
import cd.mura.hrx.service.auth.DocumentAuthService.Verification;
import jakarta.annotation.PostConstruct;
import jakarta.ejb.EJB;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;

/**
 * Page « Vérifier un document » : on saisit le code d'une fiche exportée (ou on ouvre un lien de vérification, paramètre c).
 * Réservée aux utilisateurs connectés ; chaque vérification est journalisée.
 */
@Named
@ViewScoped
public class VerifierDocumentView implements Serializable {

    @EJB private DocumentAuthService sceaux;
    @Inject private AuditService auditService;

    @Getter @Setter private String code;
    @Getter private Verification resultat;

    @PostConstruct
    public void init() {
        String c = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("c");
        if (c != null && !c.isBlank()) { code = c; verifier(); }
    }

    public void verifier() {
        resultat = sceaux.verifier(code);
        if (resultat == null) return;
        String normalise = DocumentAuthService.normaliser(code);
        code = normalise;
        DocumentAuthentifie d = resultat.document();
        auditService.log("VERIFICATION", "Documents", "DocumentAuthentifie", d == null ? null : d.getId(),
                "Vérification d'un document : " + normalise,
                switch (resultat.etat()) {
                    case AUTHENTIQUE -> "Authentique et à jour : " + d.getTitre() + " - " + d.getSalarieNom();
                    case PERIME -> "Authentique mais plus à jour : " + d.getTitre() + " - " + d.getSalarieNom();
                    case INCONNU -> "Code inconnu";
                }, resultat.etat() != Etat.INCONNU);
    }

    public boolean isAuthentique() { return resultat != null && resultat.etat() == Etat.AUTHENTIQUE; }
    public boolean isPerime() { return resultat != null && resultat.etat() == Etat.PERIME; }
    public boolean isInconnu() { return resultat != null && resultat.etat() == Etat.INCONNU; }

    public String getFormatLabel() { return resultat == null || resultat.document() == null ? "" : "PDF".equals(resultat.document().getFormat()) ? "PDF" : "Word"; }
}
