/*
 * Sélection multiple des objectifs proposés (fiche d'objectifs) : cases .hx-lot__case (data-id), barre .hx-lot.
 * Les identifiants retenus sont recopiés dans le champ caché .hx-lot__ids, relu et contrôlé par le serveur.
 */
window.hxLot = (function () {
    'use strict';
    function cases() { return Array.prototype.slice.call(document.querySelectorAll('.hx-lot__case')); }
    function maj() {
        var barre = document.querySelector('.hx-lot');
        if (!barre) return;
        var toutes = cases(), on = toutes.filter(function (c) { return c.checked; });
        toutes.forEach(function (c) { c.closest('.hx-objtab__row').classList.toggle('is-selected', c.checked); });
        barre.querySelector('.hx-lot__ids').value = on.map(function (c) { return c.dataset.id; }).join(',');
        barre.querySelector('.hx-lot__nb').textContent = on.length === 0 ? 'aucune sélectionnée' : on.length + ' sélectionnée' + (on.length > 1 ? 's' : '');
        barre.classList.toggle('is-vide', on.length === 0);
    }
    function tout(etat) { cases().forEach(function (c) { c.checked = etat; }); maj(); }
    /** Après un rafraîchissement du formulaire (saisie refusée, par exemple) : recoche la sélection connue du serveur. */
    function reprendre() {
        var champ = document.querySelector('.hx-lot__ids');
        if (!champ) return;
        var ids = champ.value.split(',');
        cases().forEach(function (c) { c.checked = ids.indexOf(c.dataset.id) >= 0; });
        maj();
    }
    document.addEventListener('change', function (ev) { if (ev.target.classList && ev.target.classList.contains('hx-lot__case')) maj(); });
    document.addEventListener('DOMContentLoaded', reprendre);
    return { tout: tout, reprendre: reprendre };
})();
