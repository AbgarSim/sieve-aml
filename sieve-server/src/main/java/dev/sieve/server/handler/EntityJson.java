package dev.sieve.server.handler;

import dev.sieve.core.model.Address;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.util.HashMap;
import java.util.Map;

/** How the Vert.x server writes a list record and an address as JSON. */
final class EntityJson {

    private EntityJson() {}

    /**
     * A list record as a JSON object.
     *
     * @param entity the record
     * @return its fields
     */
    static Map<String, Object> entity(SanctionedEntity entity) {
        Map<String, Object> entityMap = new HashMap<>(16);
        entityMap.put("id", entity.id());
        entityMap.put("entityType", entity.entityType().name());
        entityMap.put("listSource", entity.listSource().name());
        entityMap.put("primaryName", entity.primaryName().fullName());
        entityMap.put("aliases", entity.aliases().stream().map(NameInfo::fullName).toList());
        entityMap.put("addresses", entity.addresses().stream().map(EntityJson::address).toList());
        entityMap.put("nationalities", entity.nationalities());
        entityMap.put("programs", entity.programs().stream().map(SanctionsProgram::code).toList());
        entityMap.put("topics", entity.topics().stream().map(RiskTopic::name).toList());
        entityMap.put("remarks", entity.remarks());
        entityMap.put("gender", entity.gender());
        entityMap.put("deceased", entity.deceased());
        entityMap.put("listingReasons", entity.listingReasons());
        entityMap.put("vessel", entity.vessel());
        entityMap.put("images", entity.images());
        entityMap.put("links", entity.links());
        return entityMap;
    }

    /**
     * An address as a JSON object.
     *
     * @param address the address
     * @return its fields
     */
    static Map<String, Object> address(Address address) {
        Map<String, Object> map = new HashMap<>(6);
        map.put("street", address.street());
        map.put("city", address.city());
        map.put("stateOrProvince", address.stateOrProvince());
        map.put("postalCode", address.postalCode());
        map.put("country", address.country());
        map.put("fullAddress", address.fullAddress());
        return map;
    }
}
