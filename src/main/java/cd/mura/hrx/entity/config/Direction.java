package cd.mura.hrx.entity.config;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Entity
@Setter
@Getter
@Table(name = "direction")
public class Direction {

    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Id
    @Column(name = "id")
    private int id;

    @Column(name = "nom", unique = true)
    @Basic(optional = false)
    private String nom;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "abrege", unique = true)
    private String abrege;

    @Column(name = "statut")
    @Basic(optional = false)
    private int statut = 1;

    @Column(name = "date_creation", columnDefinition = "DATE")
    @Basic(optional = false)
    private LocalDate dateCreation = LocalDate.now();

    @Column(name = "date_maj")
    private LocalDate dateMaj;

    @Column(name = "cree_par")
    private int creePar;

    @Column(name = "maj_par")
    private int majPar;

    @Column(name = "dirige_par")
    private int dirigePar;

    public static final String DIRECTION = "DIRECTION", DEPARTEMENT = "DEPARTEMENT", SERVICE = "SERVICE";

    /** Type d'entité : DIRECTION (par défaut), DEPARTEMENT ou SERVICE. */
    @Column(name = "type_entite", length = 15)
    private String typeEntite;

    /** Entité à laquelle celle-ci est rattachée (ex. Département Qualité → Direction générale) ; null pour une entité de premier niveau. */
    @Column(name = "parent_id")
    private Integer parentId;

    public String getTypeEffectif() { return DEPARTEMENT.equals(typeEntite) || SERVICE.equals(typeEntite) ? typeEntite : DIRECTION; }
    public String getTypeLibelle() { return switch (getTypeEffectif()) { case DEPARTEMENT -> "Département"; case SERVICE -> "Service"; default -> "Direction"; }; }

    /**
     * Responsable qui donne l'avis « directeur » pour un collaborateur de cette entité : le responsable de l'entité,
     * sauf s'il est le collaborateur lui-même ou déjà son évaluateur (N+1) ; on remonte alors aux entités parentes.
     * Sans responsable distinct en remontant, on garde le responsable de l'entité (règle d'origine).
     */
    public static int responsableAvis(Direction d, int salarieId, int evaluateurId, java.util.function.IntFunction<Direction> charger) {
        if (d == null) return 0;
        int base = d.getDirigePar();
        java.util.Set<Integer> vus = new java.util.HashSet<>();
        Direction cur = d;
        while (cur != null && vus.add(cur.getId())) {
            int h = cur.getDirigePar();
            if (h > 0 && h != salarieId && h != evaluateurId) return h;
            cur = cur.getParentId() == null || cur.getParentId() <= 0 ? null : charger.apply(cur.getParentId());
        }
        return base;
    }

    /**
     * Même règle, en écartant les responsables qui ne peuvent pas voir la fiche (subordonné ou collègue de même niveau du collaborateur).
     * Renvoie 0 quand personne ne peut donner l'avis : le collaborateur dirige lui-même l'entité, ou son responsable est écarté.
     */
    public static int responsableAvis(Direction d, int salarieId, int evaluateurId, java.util.function.IntFunction<Direction> charger, java.util.function.IntPredicate ecarte) {
        if (d == null) return 0;
        java.util.Set<Integer> vus = new java.util.HashSet<>();
        for (Direction cur = d; cur != null && vus.add(cur.getId()); cur = cur.getParentId() == null || cur.getParentId() <= 0 ? null : charger.apply(cur.getParentId())) {
            int h = cur.getDirigePar();
            if (h > 0 && h != salarieId && h != evaluateurId && !ecarte.test(h)) return h;
        }
        int base = d.getDirigePar();
        return base <= 0 || base == salarieId || ecarte.test(base) ? 0 : base;
    }

    /** Collaborateurs rattachés à la direction (population évaluable par entité). */
    @OneToMany(mappedBy = "direction", fetch = FetchType.LAZY)
    private List<Users> collaborateurs = new ArrayList<>();

    public int hashCode() {
        return 1;
    }

}
