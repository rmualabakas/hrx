package cd.mura.hrx.entity.eval;

import cd.mura.hrx.entity.config.Users;
import jakarta.persistence.*;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.Date;

/**
 * Émission d'une fiche RH exportée (Word ou PDF) portant un sceau d'authentification : code unique imprimé en pied
 * de page avec un QR code. La vérification compare le résumé et l'empreinte enregistrés à l'émission avec l'état
 * actuel de la fiche, pour dire si le document présenté est authentique et toujours à jour.
 */
@Getter @Setter
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Entity
@Table(name = "document_authentifie",
        uniqueConstraints = @UniqueConstraint(name = "uk_document_auth_code", columnNames = "code"),
        indexes = @Index(name = "idx_document_auth_ref", columnList = "type, ref_id"))
public class DocumentAuthentifie implements Serializable {

    /** Fiches pouvant porter un sceau. */
    public static final String EVALUATION = "EVALUATION", OBJECTIFS = "OBJECTIFS", ESSAI = "ESSAI";

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private int id;

    /** Code imprimé sur le document, ex. HRX-7K3M-9QF2. */
    @Column(nullable = false, length = 20) private String code;
    @Column(nullable = false, length = 20) private String type;
    @Column(name = "ref_id", nullable = false) private int refId;
    /** PDF ou DOCX. */
    @Column(nullable = false, length = 5) private String format;

    @Column(name = "salarie_id") private Integer salarieId;
    @Column(name = "salarie_nom", length = 200) private String salarieNom;
    @Column(nullable = false, length = 250) private String titre;
    /** Données clés lisibles à l'émission (une par ligne : « Libellé : valeur »). */
    @Column(columnDefinition = "TEXT") private String resume;
    /** SHA-256 du contenu détaillé de la fiche à l'émission. */
    @Column(nullable = false, length = 64) private String empreinte;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "emis_par_id") private Users emisPar;
    @Column(name = "date_emission", nullable = false) @Temporal(TemporalType.TIMESTAMP) private Date dateEmission = new Date();

    @Column(name = "nb_verifications", nullable = false) private int nbVerifications;
    @Column(name = "derniere_verification") @Temporal(TemporalType.TIMESTAMP) private Date derniereVerification;
}
