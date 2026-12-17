package dev.sieve.ingest.uk;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Fetches the organisations the UK Home Office proscribes under Schedule 2 of the Terrorism Act
 * 2000, from the current text of the schedule on legislation.gov.uk.
 *
 * <p>The schedule is read as Crown legislation XML. Each list item is one organisation; items whose
 * name was repealed show as an ellipsis and are left out. The name before the first bracket is the
 * primary name and each bracketed part an alias; text after "including" names groups the order
 * covers too and is kept as a remark. Ids are {@code uk-proscribed-} followed by a hash of the
 * primary name, because the schedule numbers nothing.
 *
 * @see <a
 *     href="https://www.gov.uk/government/publications/proscribed-terror-groups-or-organisations--2">Proscribed
 *     terrorist groups or organisations</a>
 */
public final class UkProscribedProvider extends AbstractListProvider {

    /** Schedule 2 of the Terrorism Act 2000, current version, as legislation XML. */
    public static final String DEFAULT_URL =
            "https://www.legislation.gov.uk/ukpga/2000/11/schedule/2/data.xml";

    private static final String NS = "http://www.legislation.gov.uk/namespaces/legislation";

    /** Creates a provider that reads the schedule from legislation.gov.uk. */
    public UkProscribedProvider() {
        super(ListSource.UK_PROSCRIBED, URI.create(DEFAULT_URL), "application/xml");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the schedule from
     * @param httpClient the HTTP client to use for requests
     */
    public UkProscribedProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.UK_PROSCRIBED,
                sourceUri,
                "application/xml",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(responseBody));
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read the Terrorism Act Schedule 2 XML: " + e.getMessage(),
                    ListSource.UK_PROSCRIBED,
                    e);
        }
        Element schedule = null;
        NodeList schedules = doc.getElementsByTagNameNS(NS, "Schedule");
        for (int i = 0; i < schedules.getLength(); i++) {
            Element s = (Element) schedules.item(i);
            if ("schedule-2".equals(s.getAttribute("id"))) {
                schedule = s;
            }
        }
        if (schedule == null) {
            throw new ListIngestionException(
                    "The legislation XML has no Schedule 2", ListSource.UK_PROSCRIBED);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("uk-proscribed-");
        Instant now = Instant.now();
        NodeList items = schedule.getElementsByTagNameNS(NS, "ListItem");
        for (int i = 0; i < items.getLength(); i++) {
            String text = text(items.item(i));
            OrganisationName name = OrganisationName.parse(text);
            if (name == null) {
                continue;
            }
            entities.add(toEntity(name, ids, now));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Schedule 2 lists no organisations", ListSource.UK_PROSCRIBED);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(OrganisationName name, StableIds ids, Instant now) {
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : name.aliases()) {
            aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }
        return new SanctionedEntity(
                ids.next(name.primary()),
                EntityType.ORGANIZATION,
                ListSource.UK_PROSCRIBED,
                new NameInfo(
                        name.primary(),
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                name.including() == null ? null : "Including " + name.including(),
                List.of(
                        new SanctionsProgram(
                                "UK TA 2000 Sch. 2",
                                "Proscribed under Schedule 2 of the Terrorism Act 2000",
                                ListSource.UK_PROSCRIBED)),
                null,
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static String text(Node node) {
        return node.getTextContent().replaceAll("\\s+", " ").strip();
    }

    /**
     * An organisation name as the schedule writes it: a primary name, bracketed aliases and an
     * optional "including ..." clause.
     *
     * @param primary the name before the first bracket
     * @param aliases the bracketed names, in order
     * @param including the groups the entry says it includes, or {@code null}
     */
    record OrganisationName(String primary, List<String> aliases, String including) {

        /**
         * Reads one schedule entry.
         *
         * @param text the entry text
         * @return the name, or {@code null} for a repealed entry (an ellipsis) or a blank one
         */
        static OrganisationName parse(String text) {
            String t = text.strip().replaceAll("[.\\s]+$", "");
            if (t.isEmpty() || t.chars().allMatch(ch -> ch == '.' || ch == '…')) {
                return null;
            }
            String including = null;
            int inc = t.indexOf(" including ");
            if (inc < 0) {
                inc = t.indexOf(", including ");
            }
            if (inc >= 0) {
                including = t.substring(t.indexOf("including", inc) + "including".length()).strip();
                t = t.substring(0, inc).replaceAll("[,\\s]+$", "");
            }
            Set<String> aliases = new LinkedHashSet<>();
            StringBuilder primary = new StringBuilder();
            int depth = 0;
            StringBuilder current = new StringBuilder();
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                if (ch == '(') {
                    if (depth > 0) {
                        current.append(ch);
                    }
                    depth++;
                } else if (ch == ')' && depth > 0) {
                    depth--;
                    if (depth == 0) {
                        String alias = current.toString().strip();
                        if (!alias.isEmpty()) {
                            aliases.add(alias);
                        }
                        current.setLength(0);
                    } else {
                        current.append(ch);
                    }
                } else if (depth > 0) {
                    current.append(ch);
                } else {
                    primary.append(ch);
                }
            }
            String p = primary.toString().replaceAll("\\s+", " ").strip();
            if (p.isEmpty()) {
                return null;
            }
            aliases.remove(p);
            return new OrganisationName(p, List.copyOf(aliases), including);
        }
    }
}
