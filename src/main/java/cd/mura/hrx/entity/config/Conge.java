package cd.mura.hrx.entity.config;

import jakarta.persistence.*;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Date;

/**
 * Congé (ou absence) d'un utilisateur, du premier au dernier jour inclus. Pendant le congé :
 * l'intérim désigné agit à sa place sur les fiches qui l'attendent comme responsable (N+1, N+2, directeur),
 * les e-mails « à traiter » lui sont redirigés, les relances de l'absent sont gelées et ses échéances décalées.
 * Déclaré par la personne, son N+1 direct ou la DCHT ; un congé annulé est conservé pour l'historique.
 */
@Getter @Setter
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Entity
@Table(name = "conge", indexes = {
        @Index(name = "idx_conge_salarie", columnList = "salarie_id, debut, fin"),
        @Index(name = "idx_conge_interim", columnList = "interim_id, debut, fin")})
public class Conge implements Serializable {

    public static final String[] MOTIFS = {"Congé annuel", "Déplacement professionnel", "Mission", "Formation", "Maladie", "Congé de maternité / paternité", "Autre absence"};

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private int id;

    @Version
    private long version;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "salarie_id", nullable = false)
    private Users salarie;

    @Column(nullable = false) private LocalDate debut;
    @Column(nullable = false) private LocalDate fin;

    /** Personne qui assure l'intérim ; null : à défaut, le supérieur hiérarchique reçoit les actions à traiter. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "interim_id")
    private Users interim;

    @Column(length = 60) private String motif;
    @Column(length = 500) private String commentaire;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "declare_par_id")
    private Users declarePar;

    @Temporal(TemporalType.TIMESTAMP) @Column(name = "date_declaration") private Date dateDeclaration;

    @Column(nullable = false) private boolean annule;

    /** Récapitulatif de retour envoyé (évite les doublons). */
    @Column(name = "recap_envoye", nullable = false) private boolean recapEnvoye;

    public boolean couvre(LocalDate jour) { return !annule && jour != null && !jour.isBefore(debut) && !jour.isAfter(fin); }
    public boolean isEnCours() { return couvre(LocalDate.now()); }
    public boolean isAVenir() { return !annule && LocalDate.now().isBefore(debut); }
    public boolean isTermine() { return !annule && LocalDate.now().isAfter(fin); }
    public long getNbJours() { return ChronoUnit.DAYS.between(debut, fin) + 1; }

    public String getEtatLabel() { return annule ? "Annulé" : isEnCours() ? "En cours" : isAVenir() ? "À venir" : "Terminé"; }
    public String getEtatClasse() { return annule ? "hx-badge--draft" : isEnCours() ? "hx-badge--warn" : isAVenir() ? "hx-badge--info" : "hx-badge--done"; }

    /** Nombre de jours de ce congé compris dans [de, a] (bornes incluses). */
    public long joursDans(LocalDate de, LocalDate a) {
        if (annule || de == null || a == null || a.isBefore(de)) return 0;
        LocalDate x = debut.isAfter(de) ? debut : de, y = fin.isBefore(a) ? fin : a;
        return y.isBefore(x) ? 0 : ChronoUnit.DAYS.between(x, y) + 1;
    }
}
