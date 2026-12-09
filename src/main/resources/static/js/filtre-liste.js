/*
 * Recherche instantanée dans une petite liste de référence, sans bibliothèque.
 *
 * Un champ <input data-filtre-liste="#idDuTableau"> masque les lignes du <tbody>
 * dont le texte ne contient pas la saisie (sans tenir compte de la casse ni des accents).
 * Une ligne <tr data-filtre-vide> du même <tbody>, masquée au départ, s'affiche
 * quand aucune ligne ne correspond.
 */
(function () {
    const normaliser = (texte) => (texte || '')
        .normalize('NFD').replace(/[̀-ͯ]/g, '')
        .toLowerCase().trim();

    function brancher(champ) {
        const tableau = document.querySelector(champ.dataset.filtreListe);
        if (!tableau || !tableau.tBodies.length) return;
        const corps = tableau.tBodies[0];
        const lignes = Array.from(corps.rows).filter(tr => !tr.hasAttribute('data-filtre-vide'));
        const ligneVide = corps.querySelector('tr[data-filtre-vide]');
        const textes = lignes.map(tr => normaliser(tr.textContent));

        champ.addEventListener('input', () => {
            const q = normaliser(champ.value);
            let visibles = 0;
            lignes.forEach((tr, i) => {
                const ok = !q || textes[i].includes(q);
                tr.classList.toggle('d-none', !ok);
                if (ok) visibles++;
            });
            if (ligneVide) ligneVide.classList.toggle('d-none', visibles > 0);
        });
    }

    document.addEventListener('DOMContentLoaded', () => {
        document.querySelectorAll('input[data-filtre-liste]').forEach(brancher);
    });
})();
