package cd.mura.hrx.dao.config;

import cd.mura.hrx.entity.config.Direction;
import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

@Data
@Stateless
public class DirectionDAO implements Serializable {

    @PersistenceContext(unitName = "PU")
    protected EntityManager entityManager;
    protected Query query;

    public Direction persist(Direction direction){

        Direction response=new Direction();
        try {
            entityManager.persist(direction);
            entityManager.flush();
            entityManager.refresh(direction);
            response= direction;
        } catch (Exception x) {

            java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.SEVERE, "Operation impossible", x);
        }

        return response;
    }

    public int merge(Direction direction) {
        int data = 0;
        try {
            entityManager.merge(direction);
            entityManager.flush();

            data = 1;
        } catch (Exception x) {
            java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.SEVERE, "Operation impossible", x);
        }
        return data;
    }

    public Direction find(int id) {
        if (id <= 0) {
            return new Direction();
        }

        Direction direction = entityManager.find(Direction.class, id);
        return direction != null ? direction : new Direction();
    }

    public List<Direction> findAll() {

        List<Direction> data =new ArrayList<>();

        try{
            query = entityManager.createQuery("select U from Direction U order by U.nom") ;
            data=query.getResultList();

        } catch (Exception e) {
            java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.SEVERE, "Operation impossible", e);
        }
        return data;
    }

    /** Directions dont l'utilisateur est le directeur désigné. */
    public List<Direction> findDirigeesPar(int userId) {
        try {
            return entityManager.createQuery("select d from Direction d where d.dirigePar = :u and d.statut = 1 order by d.nom", Direction.class)
                    .setParameter("u", userId).getResultList();
        } catch (Exception e) { java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.SEVERE, "Operation impossible", e); return new ArrayList<>(); }
    }

    /** Entités dirigées par l'utilisateur et toutes celles qui y sont rattachées, à tous niveaux (avis du directeur, tableaux de bord). */
    public List<Direction> findPerimetreDirige(int userId) {
        List<Direction> res = new ArrayList<>(findDirigeesPar(userId));
        if (res.isEmpty()) return res;
        List<Direction> toutes;
        try { toutes = entityManager.createQuery("select d from Direction d where d.statut = 1 and d.parentId is not null", Direction.class).getResultList(); }
        catch (Exception e) { return res; }
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (Direction d : res) ids.add(d.getId());
        boolean ajout = true;
        while (ajout) {
            ajout = false;
            for (Direction d : toutes) if (!ids.contains(d.getId()) && ids.contains(d.getParentId())) { ids.add(d.getId()); res.add(d); ajout = true; }
        }
        return res;
    }

    public List<Direction> findAllActif() {

        List<Direction> data =new ArrayList<>();

        try{
            query = entityManager.createQuery("select U from Direction U where  U.statut=?1 order by U.nom") ;
            query.setParameter(1,1);
            data=query.getResultList();

        } catch (Exception e) {
            java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.SEVERE, "Operation impossible", e);
        }
        return data;
    }

    public int remove(Direction direction) {

        int data = 0;
        try {
            Direction Direction1 = entityManager.merge(direction);
            entityManager.remove(Direction1);
            data = 1;
        } catch (Exception x) {
            java.util.logging.Logger.getLogger(getClass().getName()).log(java.util.logging.Level.SEVERE, "Operation impossible", x);
        }
        return data;
    }

}
