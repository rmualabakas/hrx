package cd.mura.hrx.entity.config;

import jakarta.persistence.*;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.Date;

/**
 * E-mail qui n'a pas été remis à son destinataire parce qu'il était en congé : soit redirigé vers l'intérim
 * (relaiId renseigné), soit simplement mis de côté. Repris dans le récapitulatif envoyé au retour.
 */
@Getter @Setter
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Entity
@Table(name = "notification_differee", indexes = @Index(name = "idx_notif_diff_conge", columnList = "conge_id"))
public class NotificationDifferee implements Serializable {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private int id;

    @Column(name = "conge_id", nullable = false) private int congeId;
    @Column(name = "destinataire_id", nullable = false) private int destinataireId;
    @Column(nullable = false, length = 40) private String type;
    @Column(nullable = false, length = 300) private String sujet;
    /** Personne à qui l'e-mail a été redirigé (intérim ou supérieur), null s'il a seulement été mis de côté. */
    @Column(name = "relai_id") private Integer relaiId;
    @Column(name = "relai_nom", length = 200) private String relaiNom;
    @Temporal(TemporalType.TIMESTAMP) @Column(nullable = false) private Date date = new Date();
}
