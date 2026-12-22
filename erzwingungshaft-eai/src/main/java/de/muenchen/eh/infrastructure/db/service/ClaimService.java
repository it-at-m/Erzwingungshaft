package de.muenchen.eh.infrastructure.db.service;

import de.muenchen.eh.infrastructure.db.entity.Claim;
import de.muenchen.eh.infrastructure.db.entity.ClaimEfile;
import de.muenchen.eh.infrastructure.db.entity.ClaimImport;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Root;
import jakarta.transaction.Transactional;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.apache.camel.Exchange;
import org.springframework.stereotype.Service;

@Service
@Transactional
@RequiredArgsConstructor
@Log4j2
public class ClaimService {

    /** Exchange property containing import directories excluded from the current batch run. */
    public static final String EXCLUDED_IMPORT_DIRECTORIES = "batchExcludedImportDirectories";

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * Selects complete, unprocessed imports for claim processing. The batch coordinator passes
     * {@link #EXCLUDED_IMPORT_DIRECTORIES} as a list of import directories derived from failed PDF
     * keys. When the list is present and nonempty, matching {@code outputDirectory} values are
     * excluded from this query; an absent or empty list adds no exclusion. The property applies
     * only to this exchange and does not persist a case status.
     *
     * <p>
     * The filter was introduced in commit {@code 1ff25c25b69bc7efbfa52cd804ddd56c9cf6e4a8}.
     * Reverting that entire commit would also undo the batch coordination; remove the filter
     * selectively if only this check is to be lifted: remove the {@code excluded} property read
     * together with its {@code @SuppressWarnings} annotation, and replace the following
     * {@code if/else} block with {@code query.where(completeAndUnprocessed)}. Keep the property
     * constant while it is still referenced by the batch coordinator.
     * </p>
     *
     * @param exchange exchange carrying the optional list of excluded import directories
     * @return complete, unprocessed imports not excluded by the list
     */
    public List<ClaimImport> claimsForProcessing(Exchange exchange) {

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<ClaimImport> query = cb.createQuery(ClaimImport.class);
        Root<ClaimImport> claimImportRoot = query.from(ClaimImport.class);

        Join<ClaimImport, Claim> claimImportClaimJoin = claimImportRoot.join("claim", JoinType.LEFT);

        var completeAndUnprocessed = cb.and(cb.equal(claimImportRoot.get("isDataImport"), true),
                cb.equal(claimImportRoot.get("isAntragImport"), true),
                cb.equal(claimImportRoot.get("isBescheidImport"), true),
                cb.isNull(claimImportClaimJoin));
        @SuppressWarnings("unchecked")
        List<String> excluded = exchange.getProperty(EXCLUDED_IMPORT_DIRECTORIES, List.class);
        if (excluded != null && !excluded.isEmpty()) {
            query.where(completeAndUnprocessed, cb.not(claimImportRoot.get("outputDirectory").in(excluded)));
        } else {
            query.where(completeAndUnprocessed);
        }
        List<ClaimImport> claimImports = entityManager.createQuery(query).getResultList();
        log.info("Claims found for processing : {}", claimImports.size());
        return claimImports;
    }

    public List<Claim> claimEfilesWithCorrespondingGId(String geschaeftspartnerId) {

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();

        CriteriaQuery<Claim> query = cb.createQuery(Claim.class);
        Root<ClaimImport> claimImportRoot = query.from(ClaimImport.class);
        Join<ClaimImport, Claim> claimImportClaimJoin = claimImportRoot.join("claim", JoinType.INNER);
        Join<Claim, ClaimEfile> claimClaimFileJoin = claimImportClaimJoin.join("claimEfile", JoinType.INNER);
        query.select(claimImportClaimJoin);
        query.where(cb.equal(claimImportRoot.get("geschaeftspartnerId"), geschaeftspartnerId));
        return entityManager.createQuery(query).getResultList();

    }

}
