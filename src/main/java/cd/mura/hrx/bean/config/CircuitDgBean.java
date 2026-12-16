package cd.mura.hrx.bean.config;

import cd.mura.hrx.dao.config.UserDAO;
import cd.mura.hrx.entity.config.Users;
import cd.mura.hrx.service.CircuitDgService;
import jakarta.ejb.EJB;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Named;

import java.util.HashMap;
import java.util.Map;

/** Rappel affiché à côté du circuit d'un collaborateur quand le circuit Direction générale le remplace. */
@Named("circuitDg")
@RequestScoped
public class CircuitDgBean {

    @EJB private CircuitDgService service;
    @EJB private UserDAO userDAO;
    private final Map<Integer, String> notes = new HashMap<>();

    public String note(Integer userId) {
        if (userId == null || userId <= 0) return "";
        return notes.computeIfAbsent(userId, id -> {
            Users u = userDAO.findAccountById(id);
            return u != null && service.applicable(u, null) ? service.parcours(u, null) : "";
        });
    }
}
