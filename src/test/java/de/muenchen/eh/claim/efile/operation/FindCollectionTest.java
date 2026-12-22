package de.muenchen.eh.claim.efile.operation;

import de.muenchen.eakte.api.rest.model.Objektreferenz;
import de.muenchen.eakte.api.rest.model.ReadApentryAntwortDTO;
import de.muenchen.eh.db.repository.ClaimEfileRepository;
import de.muenchen.eh.db.service.ClaimService;
import de.muenchen.eh.log.LogServiceClaim;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FindCollectionTest {

    @Test
    void gpIdFilter_matchesBothFormats() throws Exception {
        // Mocks für Konstruktor-Parameter
        OperationIdFactory opIdFactory = Mockito.mock(OperationIdFactory.class);
        LogServiceClaim logServiceClaim = Mockito.mock(LogServiceClaim.class);
        ClaimEfileRepository claimEfileRepository = Mockito.mock(ClaimEfileRepository.class);
        ClaimService claimService = Mockito.mock(ClaimService.class);

        FindCollection findCollection = new FindCollection(opIdFactory, logServiceClaim, claimEfileRepository, claimService);

        // Testdaten im gewünschten Format
        Objektreferenz o1 = new Objektreferenz();
        o1.setObjname("9512.3/SKA-3-2/1000015001-1000020000");
        Objektreferenz o2 = new Objektreferenz();
        o2.setObjname("9512.3/1000015001-1000020000");

        List<Objektreferenz> objektList = Arrays.asList(o1, o2);

        // optional: Daten auch über collectionCache bereitstellen (wie vom Nutzer vorgeschlagen)
        ReadApentryAntwortDTO dto = new ReadApentryAntwortDTO();
        dto.setGiobjecttype(objektList);
        findCollection.setCollectionCache(Optional.of(dto));

        // private gpIdFilter via Reflection aufrufen
        Method gpFilter = FindCollection.class.getDeclaredMethod("gpIdFilter", List.class, long.class);
        gpFilter.setAccessible(true);

        @SuppressWarnings("unchecked")
        List<Objektreferenz> result = (List<Objektreferenz>) gpFilter.invoke(findCollection, objektList, 1000016000L);

        // beide Einträge sollten passen (1000016000 liegt in 1000015001-1000020000)
        assertEquals(2, result.size());
    }
}