package dev.sieve.ingest.aztfs;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Fetches Azerbaijan's domestic list of persons subject to targeted financial sanctions, published
 * by the State Security Service on its targeted financial sanctions site (hms.gov.az).
 *
 * <p>The "Domestic list" page links the list as PDF, XML and HTML. The XML file name is a hash that
 * changes with each update, so the provider reads the page first and follows the XML link. The file
 * uses the field layout of the UN Security Council consolidated list: each {@code INDIVIDUAL} has a
 * sequence number ({@code DATAID}), the name in Latin capitals split into first name, surname and
 * patronymic, the name in Azerbaijani as written in the original script, and a date of birth. The
 * Latin name, as the publisher orders it, is the primary name; the Azerbaijani name is an alias.
 * Each person becomes one entity tagged {@link RiskTopic#SANCTION}, with id {@code az-tfs-} plus
 * the {@code DATAID}. An {@code ENTITY} section is read the same way when it holds any records.
 *
 * @see <a href="https://hms.gov.az/en/olkedaxili-siyahi">State Security Service: Domestic list</a>
 */
public final class AzDomesticListProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://hms.gov.az/en/olkedaxili-siyahi";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "AZ-DOMESTIC",
                    "Azerbaijan domestic list (targeted financial sanctions)",
                    ListSource.AZ_DOMESTIC_SANCTIONS);

    private static final Pattern XML_LINK =
            Pattern.compile("(?i)href=\"([^\"]+\\.xml(?:\\?[^\"]*)?)\"");

    private final URI pageUri;

    /** Creates a provider that reads the State Security Service's domestic list page. */
    public AzDomesticListProvider() {
        super(ListSource.AZ_DOMESTIC_SANCTIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the XML file
     * @param httpClient the HTTP client to use
     */
    public AzDomesticListProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.AZ_DOMESTIC_SANCTIONS, pageUri, "*/*", httpClient, Duration.ofSeconds(60));
        this.pageUri = pageUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(pageUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Azerbaijan domestic list page failed [status=" + page.statusCode() + "]");
        }
        String link = xmlLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("Azerbaijan domestic list page no longer links an XML file");
        }
        URI file = pageUri.resolve(link.replace("&amp;", "&").replace(" ", "%20"));
        log.info("Azerbaijan domestic list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "application/xml, */*")
                .GET()
                .build();
    }

    /** The first link to an XML file on the domestic list page, or {@code null}. */
    static String xmlLink(String html) {
        Matcher m = XML_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(responseBody));
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read the Azerbaijan domestic list XML: " + e.getMessage(),
                    ListSource.AZ_DOMESTIC_SANCTIONS,
                    e);
        }
        if (!"CONSOLIDATED_LIST".equals(doc.getDocumentElement().getTagName())) {
            throw new ListIngestionException(
                    "Azerbaijan domestic list XML has no CONSOLIDATED_LIST root; the format"
                            + " changed",
                    ListSource.AZ_DOMESTIC_SANCTIONS);
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        NodeList people = doc.getElementsByTagName("INDIVIDUAL");
        for (int i = 0; i < people.getLength(); i++) {
            SanctionedEntity entity =
                    toEntity((Element) people.item(i), EntityType.INDIVIDUAL, now);
            if (entity != null && ids.add(entity.id())) {
                entities.add(entity);
            }
        }
        NodeList organisations = doc.getElementsByTagName("ENTITY");
        for (int i = 0; i < organisations.getLength(); i++) {
            SanctionedEntity entity =
                    toEntity((Element) organisations.item(i), EntityType.ENTITY, now);
            if (entity != null && ids.add(entity.id())) {
                entities.add(entity);
            }
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Element record, EntityType type, Instant now) {
        String dataId = text(record, "DATAID");
        String first = text(record, "FIRST_NAME");
        String second = text(record, "SECOND_NAME");
        String third = text(record, "THIRD_NAME");
        String fourth = text(record, "FOURTH_NAME");
        String full = join(" ", first, second, third, fourth);
        if (dataId == null || full == null) {
            return null;
        }
        boolean person = type == EntityType.INDIVIDUAL;
        NameInfo primary =
                new NameInfo(
                        full,
                        person ? first : null,
                        person ? second : null,
                        person ? join(" ", third, fourth) : null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        List<NameInfo> aliases = new ArrayList<>();
        String original = text(record, "NAME_ORIGINAL_SCRIPT");
        if (original != null && !original.equalsIgnoreCase(full)) {
            aliases.add(
                    new NameInfo(
                            original,
                            null,
                            null,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            ScriptType.LATIN));
        }
        for (Element alias : children(record, person ? "INDIVIDUAL_ALIAS" : "ENTITY_ALIAS")) {
            String name = text(alias, "ALIAS_NAME");
            if (name != null) {
                aliases.add(
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                "Low".equalsIgnoreCase(text(alias, "QUALITY"))
                                        ? NameStrength.WEAK
                                        : NameStrength.STRONG,
                                null));
            }
        }
        List<LocalDate> births = new ArrayList<>();
        for (Element birth : children(record, "INDIVIDUAL_DATE_OF_BIRTH")) {
            LocalDate date = date(text(birth, "DATE"));
            if (date == null && text(birth, "YEAR") != null) {
                date = date(text(birth, "YEAR") + "-01-01");
            }
            if (date != null && !births.contains(date)) {
                births.add(date);
            }
        }
        LocalDate listedOn = date(text(record, "LISTED_ON"));
        String remarks = join("\n", "Domestic list entry " + dataId, text(record, "COMMENTS1"));
        return new SanctionedEntity(
                "az-tfs-" + dataId.replaceAll("[^A-Za-z0-9-]", ""),
                type,
                ListSource.AZ_DOMESTIC_SANCTIONS,
                primary,
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                births,
                List.of(),
                remarks,
                List.of(PROGRAM),
                listedOn == null ? null : listedOn.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> result = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element e && e.getTagName().equals(tag)) {
                result.add(e);
            }
        }
        return result;
    }

    /** The trimmed text of the first direct child with this tag, or {@code null} when blank. */
    private static String text(Element parent, String tag) {
        for (Element e : children(parent, tag)) {
            String value = e.getTextContent().replace('\u00a0', ' ').strip();
            return value.isEmpty() ? null : value.replaceAll("\\s+", " ");
        }
        return null;
    }

    private static String join(String separator, String... parts) {
        StringJoiner joiner = new StringJoiner(separator);
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                joiner.add(part.strip());
            }
        }
        return joiner.length() == 0 ? null : joiner.toString();
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
