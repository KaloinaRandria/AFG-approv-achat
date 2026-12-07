package afg.achat.afgApprovAchat.repository;

import afg.achat.afgApprovAchat.model.VEtatStock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VEtatStockRepo extends JpaRepository<VEtatStock, Integer> {

    /**
     * Condition SQL : l'article de la ligne n'est pas inactif.
     * Les articles inactifs n'ont plus d'état de stock ni d'alertes.
     */
    String GERE_EN_STOCK = """
             NOT EXISTS (
                SELECT 1
                FROM article a_stock
                WHERE a_stock.id_article = v_etat_stock.id_article
                  AND a_stock.actif = false
            )
            """;

    @Query("SELECT v FROM VEtatStock v WHERE v.codeArticle = :codeArticle")
    VEtatStock findByCodeArticle(String codeArticle);

    //Pagination + recherche globale (pour la liste)
    Page<VEtatStock> findByCodeArticleContainingIgnoreCaseOrDesignationContainingIgnoreCase(
            String code,
            String designation,
            Pageable pageable
    );

    @Query(
            value = """
            SELECT *
            FROM v_etat_stock
            WHERE (CAST(stock_disponible AS numeric) <= 0
               OR CAST(stock_disponible AS numeric) <= CAST(seuil_min AS numeric))
              AND""" + GERE_EN_STOCK + """
            ORDER BY v_etat_stock.code_article DESC
        """,
            countQuery = """
            SELECT COUNT(*)
            FROM v_etat_stock
            WHERE (CAST(stock_disponible AS numeric) <= 0
               OR CAST(stock_disponible AS numeric) <= CAST(seuil_min AS numeric))
              AND""" + GERE_EN_STOCK,
            nativeQuery = true
    )
    Page<VEtatStock> findAlertesPage(Pageable pageable);



    @Query(
            value = """
      SELECT COUNT(*)
      FROM v_etat_stock
      WHERE (CAST(stock_disponible AS DECIMAL(18,2)) <= 0
         OR CAST(stock_disponible AS DECIMAL(18,2)) <= CAST(seuil_min AS DECIMAL(18,2)))
        AND""" + GERE_EN_STOCK,
            nativeQuery = true
    )
    long countAlertes();

    @Query(
            value = """
      SELECT *
      FROM v_etat_stock
      WHERE v_etat_stock.code_article IN (:codes)
        AND (
            CAST(stock_disponible AS DECIMAL(18,2)) <= 0
            OR CAST(stock_disponible AS DECIMAL(18,2)) <= CAST(seuil_min AS DECIMAL(18,2))
        )
        AND""" + GERE_EN_STOCK,
            nativeQuery = true
    )
    List<VEtatStock> findAlertesForCodes(@Param("codes") java.util.List<String> codes);

    @Query(
            value = """
          SELECT *
          FROM v_etat_stock
          WHERE (CAST(stock_disponible AS numeric) <= 0
             OR CAST(stock_disponible AS numeric) <= CAST(seuil_min AS numeric))
            AND""" + GERE_EN_STOCK + """
          ORDER BY code_article DESC
        """,
            nativeQuery = true
    )
    List<VEtatStock> findAlertesAll();

    /**
     * Liste de l'état de stock : articles au mouvement le plus récent d'abord (même date que
     * l'historique des mouvements), puis les articles sans mouvement, par code.
     */
    @Query(value = """
SELECT v.*
FROM v_etat_stock v
JOIN article a ON a.id_article = v.id_article
JOIN famille f ON f.id_famille = a.id_famille
LEFT JOIN (
    SELECT h.id_article, MAX(h.date_mouvement) AS date_dernier_mouvement
    FROM v_historique_mouvement_stock h
    GROUP BY h.id_article
) m ON m.id_article = v.id_article
WHERE 1=1
  AND (:code = '' OR lower(coalesce(v.code_article,'')) LIKE lower(concat('%', :code, '%')))
  AND (:designation = '' OR lower(coalesce(v.designation,'')) LIKE lower(concat('%', :designation, '%')))
  AND (:udm = '' OR lower(coalesce(v.unite_de_mesure,'')) LIKE lower(concat('%', :udm, '%'))
               OR lower(coalesce(v.desc_udm,'')) LIKE lower(concat('%', :udm, '%')))
  AND (:familleId IS NULL OR f.id_famille = :familleId)
  AND (:informatiqueSeulement = false OR f.materiel_informatique)
  AND COALESCE(a.actif, true)

  AND (
        :etat = '' OR
        (:etat = 'RUPTURE' AND CAST(v.stock_disponible AS numeric) <= 0)
        OR
        (:etat = 'SEUIL'
            AND CAST(v.stock_disponible AS numeric) > 0
            AND CAST(v.stock_disponible AS numeric) <= CAST(v.seuil_min AS numeric)
        )
        OR
        (:etat = 'NORMAL'
            AND CAST(v.stock_disponible AS numeric) > CAST(v.seuil_min AS numeric)
        )
        OR
        (:etat = 'ALERTE'
            AND (CAST(v.stock_disponible AS numeric) <= 0
                 OR CAST(v.stock_disponible AS numeric) <= CAST(v.seuil_min AS numeric))
        )
  )
ORDER BY m.date_dernier_mouvement DESC NULLS LAST, v.code_article ASC
""",
            countQuery = """
SELECT COUNT(*)
FROM v_etat_stock v
JOIN article a ON a.id_article = v.id_article
JOIN famille f ON f.id_famille = a.id_famille
WHERE 1=1
  AND (:code = '' OR lower(coalesce(v.code_article,'')) LIKE lower(concat('%', :code, '%')))
  AND (:designation = '' OR lower(coalesce(v.designation,'')) LIKE lower(concat('%', :designation, '%')))
  AND (:udm = '' OR lower(coalesce(v.unite_de_mesure,'')) LIKE lower(concat('%', :udm, '%'))
               OR lower(coalesce(v.desc_udm,'')) LIKE lower(concat('%', :udm, '%')))
  AND (:familleId IS NULL OR f.id_famille = :familleId)
  AND (:informatiqueSeulement = false OR f.materiel_informatique)
  AND COALESCE(a.actif, true)

  AND (
        :etat = '' OR
        (:etat = 'RUPTURE' AND CAST(v.stock_disponible AS numeric) <= 0)
        OR
        (:etat = 'SEUIL'
            AND CAST(v.stock_disponible AS numeric) > 0
            AND CAST(v.stock_disponible AS numeric) <= CAST(v.seuil_min AS numeric)
        )
        OR
        (:etat = 'NORMAL'
            AND CAST(v.stock_disponible AS numeric) > CAST(v.seuil_min AS numeric)
        )
        OR
        (:etat = 'ALERTE'
            AND (CAST(v.stock_disponible AS numeric) <= 0
                 OR CAST(v.stock_disponible AS numeric) <= CAST(v.seuil_min AS numeric))
        )
  )
""",
            nativeQuery = true)
    Page<VEtatStock> searchMulti(
            @Param("code") String code,
            @Param("designation") String designation,
            @Param("udm") String udm,
            @Param("etat") String etat,
            @Param("familleId") Integer familleId,
            @Param("informatiqueSeulement") boolean informatiqueSeulement,
            Pageable pageable
    );

    @Query(value = """
SELECT v.*
FROM v_etat_stock v
JOIN article a ON a.id_article = v.id_article
JOIN famille f ON f.id_famille = a.id_famille
WHERE f.materiel_informatique
  AND COALESCE(a.actif, true)
  AND (CAST(v.stock_disponible AS numeric) <= 0
       OR CAST(v.stock_disponible AS numeric) <= CAST(v.seuil_min AS numeric))
ORDER BY v.code_article DESC
""", nativeQuery = true)
    List<VEtatStock> findAlertesMaterielInformatique();

    @Query(value = """
SELECT COUNT(*)
FROM v_etat_stock v
JOIN article a ON a.id_article = v.id_article
JOIN famille f ON f.id_famille = a.id_famille
WHERE f.materiel_informatique
  AND COALESCE(a.actif, true)
  AND (CAST(v.stock_disponible AS numeric) <= 0
       OR CAST(v.stock_disponible AS numeric) <= CAST(v.seuil_min AS numeric))
""", nativeQuery = true)
    long countAlertesMaterielInformatique();

}
