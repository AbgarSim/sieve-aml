package dev.sieve.ingest.ukpsc;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.eu.EuConsolidatedProvider;
import dev.sieve.ingest.ofac.OfacSdnProvider;
import dev.sieve.ingest.privacy.Removals;
import dev.sieve.ingest.uk.UkHmtProvider;
import dev.sieve.ingest.ukpsc.BasicCompanyData.Company;
import dev.sieve.ingest.ukpsc.PscLinkFinder.Link;
import dev.sieve.ingest.un.UnConsolidatedProvider;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Derives UK companies controlled by sanctioned parties from the UK register of people with
 * significant control (PSC), which Companies House publishes as a free daily snapshot.
 *
 * <p>OFAC blocks the property of entities owned 50% or more by blocked persons, and UK, EU and UN
 * asset freezes reach the entities a designated party owns or controls, so such companies are
 * sanctioned in practice without appearing on a list. The fetch reads the UK, OFAC SDN, EU and UN
 * lists, streams the PSC snapshot (a zip of about 2.7 GB holding one JSON record per line) and
 * keeps the entries in which a listed party controls a UK company: more than 50% of its shares or
 * votes, or the right to appoint and remove its board ({@link PscControl#majority()}). How a
 * register entry is matched to a listed party is set out in {@link PscLinkFinder}. Companies
 * controlled by a company found are followed down, up to {@value PscLinkFinder#MAX_DEPTH} levels,
 * and so are the subsidiaries of listed companies whose UK company number the list states. The
 * snapshot is read as a stream and only controlling entries of UK-registered owners are kept, so
 * the whole file is never held in memory.
 *
 * <p>A list that cannot be read tonight is left out and named in the log, so that one list's
 * outage does not take the whole register with it; the fetch fails only when no list can be read.
 *
 * <p>The register gives only the company's number, so its name, registered office and status come
 * from Companies House's free company data file. A company missing from it has been dissolved and
 * is left out, as is a company that is listed itself, by number or by name.
 *
 * <p>Each company becomes an entity tagged {@link RiskTopic#SANCTION_LINKED} with id {@code
 * ukpsc-<company number>}, a program per list that names a controlling party ({@code OFAC SDN 50%
 * rule}), a remark per controlling entry naming the owner, its list and how it controls the
 * company, and a {@link RelationType#LINKED} relation to the owner's record: the listed party's own
 * entity, or the company in this list that sits between. Only listed parties and companies are
 * named; no other person in the register is kept.
 *
 * @see <a href="https://download.companieshouse.gov.uk/en_pscdata.html">PSC snapshot</a>
 * @see <a href="https://download.companieshouse.gov.uk/en_output.html">Free company data
 *     product</a>
 */
public final class UkPscLinkedProvider extends AbstractListProvider {

    static final String ID_PREFIX = "ukpsc-";
    static final String PROGRAM_SUFFIX = " 50% rule";
    static final String COMPANY_PAGE =
            "https://find-and-update.company-information.service.gov.uk/company/";

    private static final String DEFAULT_PSC_PAGE =
            "https://download.companieshouse.gov.uk/en_pscdata.html";
    private static final String DEFAULT_COMPANY_PAGE =
            "https://download.companieshouse.gov.uk/en_output.html";
    private static final Pattern PSC_FILE =
            Pattern.compile("persons-with-significant-control-snapshot-\\d{4}-\\d{2}-\\d{2}\\.zip");
    private static final Pattern COMPANY_FILE =
            Pattern.compile("BasicCompanyDataAsOneFile-\\d{4}-\\d{2}-\\d{2}\\.zip");

    private final URI companyPage;
    private final long minimumLines;
    private final List<ListProvider> listings;
    private volatile Map<String, List<Link>> controlled = Map.of();
    private volatile Map<String, Company> companies = Map.of();
    private volatile Set<String> listedNames = Set.of();
    private volatile List<PscCompanyOwners> owners = List.of();

    /** Creates a provider that reads the public lists and the Companies House downloads. */
    public UkPscLinkedProvider() {
        super(
                ListSource.UK_PSC_LINKED,
                URI.create(DEFAULT_PSC_PAGE),
                "text/html",
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(30))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                Duration.ofMinutes(30));
        this.companyPage = URI.create(DEFAULT_COMPANY_PAGE);
        this.minimumLines = 1_000_000;
        this.listings =
                List.of(
                        new UkHmtProvider(),
                        new OfacSdnProvider(),
                        new EuConsolidatedProvider(),
                        new UnConsolidatedProvider());
    }

    /**
     * Creates a provider with custom pages, lists and HTTP client (for testing).
     *
     * @param pscPage the download page that names the day's PSC snapshot
     * @param companyPage the download page that names the month's company data file
     * @param listings the sanctions lists whose parties are looked for
     * @param httpClient the HTTP client to use for Companies House requests
     */
    public UkPscLinkedProvider(
            URI pscPage, URI companyPage, List<ListProvider> listings, HttpClient httpClient) {
        super(ListSource.UK_PSC_LINKED, pscPage, "text/html", httpClient, Duration.ofMinutes(30));
        this.companyPage = companyPage;
        this.minimumLines = 1;
        this.listings = List.copyOf(listings);
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        Instant started = Instant.now();
        List<SanctionedEntity> listed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (ListProvider listing : listings) {
            try {
                listed.addAll(listing.fetch());
            } catch (ListIngestionException e) {
                // one list down for a night should not take the whole register with it
                failed.add(listing.source().displayName());
                log.warn(
                        "UK PSC: going on without a list [source={}, error={}]",
                        listing.source(),
                        e.getMessage());
            }
        }
        if (failed.size() == listings.size()) {
            throw new IOException("UK PSC: could not read any list: " + String.join(", ", failed));
        }
        PscLinkFinder finder = new PscLinkFinder(listed);
        log.info(
                "UK PSC: read lists [entities={}, listedCompanyNumbers={}, seconds={}]",
                listed.size(),
                finder.listedCompanyNumbers().size(),
                Duration.between(started, Instant.now()).toSeconds());

        URI pscFile = file(client, sourceUri(), PSC_FILE);
        try (InputStream zip = open(client, pscFile);
                BufferedReader reader = firstEntry(zip, pscFile)) {
            finder.readAll(reader);
        }
        Map<String, List<Link>> found = finder.controlled();
        List<PscCompanyOwners> ownersFound = owners(listed, finder.owners());
        log.info(
                "UK PSC: read register [file={}, lines={}, controlling={}, companies={}, seconds={}]",
                pscFile,
                finder.lines(),
                finder.controlling(),
                found.size(),
                Duration.between(started, Instant.now()).toSeconds());
        if (finder.lines() < minimumLines) {
            throw new IOException(
                    "UK PSC: the snapshot held only " + finder.lines() + " lines, cut short?");
        }

        Map<String, Company> described = Map.of();
        if (!found.isEmpty()) {
            URI companyFile = file(client, companyPage, COMPANY_FILE);
            try (InputStream zip = open(client, companyFile);
                    BufferedReader reader = firstEntry(zip, companyFile)) {
                described = BasicCompanyData.read(reader, found.keySet());
            }
            log.info(
                    "UK PSC: described companies [file={}, live={}, seconds={}]",
                    companyFile,
                    described.size(),
                    Duration.between(started, Instant.now()).toSeconds());
        }
        Set<String> names = new HashSet<>();
        for (SanctionedEntity entity : listed) {
            if (PscLinkFinder.legalEntity(entity.entityType())) {
                names.add(PscLinkFinder.companyKey(entity.primaryName().fullName()));
                entity.aliases().forEach(a -> names.add(PscLinkFinder.companyKey(a.fullName())));
            }
        }
        names.remove("");
        controlled = found;
        companies = described;
        owners = ownersFound;
        listedNames = names;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        if (controlled.isEmpty()) {
            throw new ListIngestionException(
                    "UK PSC: no UK companies found under listed parties", ListSource.UK_PSC_LINKED);
        }
        // live, not listed by name; then keep those with a chain of kept companies to a party
        Set<String> candidates = new HashSet<>();
        int listedByName = 0;
        for (String number : controlled.keySet()) {
            Company company = companies.get(number);
            if (company == null || company.name() == null) {
                continue;
            }
            if (listedNames.contains(PscLinkFinder.companyKey(company.name()))) {
                listedByName++;
                continue;
            }
            candidates.add(number);
        }
        if (listedByName > 0) {
            log.info(
                    "UK PSC: left out companies listed under their own name [companies={}]",
                    listedByName);
        }
        Set<String> kept = new HashSet<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String number : candidates) {
                if (!kept.contains(number)
                        && controlled.get(number).stream()
                                .anyMatch(
                                        link ->
                                                link.party() != null
                                                        || kept.contains(link.ownerCompany()))) {
                    kept.add(number);
                    changed = true;
                }
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String number : controlled.keySet()) {
            if (kept.contains(number)) {
                entities.add(toEntity(companies.get(number), kept));
            }
        }
        return entities;
    }

    private SanctionedEntity toEntity(Company company, Set<String> kept) {
        List<SanctionsProgram> programs = new ArrayList<>();
        for (ListSource list : lists(company.number(), kept, new HashSet<>())) {
            programs.add(
                    new SanctionsProgram(
                            list.displayName() + PROGRAM_SUFFIX,
                            "Controlled by a party on the " + list.displayName() + " list",
                            ListSource.UK_PSC_LINKED));
        }
        StringJoiner remarks = new StringJoiner("\n");
        List<Relation> relations = new ArrayList<>();
        Set<String> targets = new HashSet<>();
        Instant listed = null;
        for (Link link : controlled.get(company.number())) {
            StringBuilder line = new StringBuilder("Controlled by ");
            String target;
            Instant since = since(link.notifiedOn());
            if (link.party() != null) {
                SanctionedEntity owner = link.party().entity();
                target = owner.id();
                line.append(owner.primaryName().fullName())
                        .append(", listed on ")
                        .append(owner.listSource().displayName());
                String codes =
                        String.join(
                                ", ",
                                owner.programs().stream().map(SanctionsProgram::code).toList());
                if (!codes.isEmpty()) {
                    line.append(" under ").append(codes);
                }
                line.append(" (matched by ").append(link.party().matchedBy()).append(")");
                Instant designated = owner.listedDate();
                if (designated != null && (since == null || designated.isAfter(since))) {
                    since = designated;
                }
            } else if (kept.contains(link.ownerCompany())) {
                target = ID_PREFIX + link.ownerCompany();
                Company owner = companies.get(link.ownerCompany());
                line.append(owner == null ? link.ownerName() : owner.name())
                        .append(" (company ")
                        .append(link.ownerCompany())
                        .append("), itself controlled by a listed party");
            } else {
                continue;
            }
            line.append(": ").append(link.control().describe());
            if (link.notifiedOn() != null) {
                line.append(", notified ").append(link.notifiedOn());
            }
            remarks.add(line.toString());
            if (targets.add(target)) {
                relations.add(
                        new Relation(
                                RelationType.LINKED,
                                target,
                                "Person with significant control: " + link.control().describe(),
                                link.control().share(),
                                link.notifiedOn(),
                                null));
            }
            if (since != null && (listed == null || since.isBefore(listed))) {
                listed = since;
            }
        }
        if (company.category() != null || company.status() != null) {
            StringJoiner about = new StringJoiner(", ");
            if (company.category() != null) {
                about.add(company.category());
            }
            if (company.status() != null) {
                about.add(company.status());
            }
            if (company.incorporated() != null) {
                about.add("incorporated " + company.incorporated());
            }
            remarks.add("Companies House: " + about);
        }
        remarks.add("Source: " + COMPANY_PAGE + company.number());

        List<NameInfo> aliases = new ArrayList<>();
        for (String previous : company.previousNames()) {
            aliases.add(
                    new NameInfo(
                            previous,
                            null,
                            null,
                            null,
                            null,
                            NameType.FKA,
                            NameStrength.STRONG,
                            null));
        }
        return new SanctionedEntity(
                ID_PREFIX + company.number(),
                EntityType.ENTITY,
                ListSource.UK_PSC_LINKED,
                new NameInfo(
                        company.name(),
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                aliases,
                company.address() == null ? List.of() : List.of(company.address()),
                List.of(
                        new Identifier(
                                IdentifierType.BUSINESS_REGISTRATION,
                                company.number(),
                                "United Kingdom",
                                "UK company number")),
                List.of("United Kingdom"),
                List.of(),
                List.of(),
                List.of(),
                remarks.toString(),
                programs,
                listed,
                Instant.now(),
                Set.of(RiskTopic.SANCTION_LINKED),
                relations);
    }

    /**
     * The owners the register names for listed UK companies, from the last successful fetch: one
     * entry per company number a list states, with the list records that state it. Owners named in
     * a removal request (see {@link Removals}) are left out.
     *
     * @return the owners, empty before the first fetch
     */
    public List<PscCompanyOwners> owners() {
        return owners;
    }

    private List<PscCompanyOwners> owners(
            List<SanctionedEntity> listed, Map<String, List<PscOwner>> byNumber) {
        Map<String, List<String>> records = new LinkedHashMap<>();
        for (SanctionedEntity entity : listed) {
            if (!PscLinkFinder.legalEntity(entity.entityType())) {
                continue;
            }
            for (Identifier identifier : entity.identifiers()) {
                String number = PscLinkFinder.ukCompanyNumber(identifier);
                if (number != null) {
                    List<String> keys = records.computeIfAbsent(number, k -> new ArrayList<>());
                    String key = entity.listSource().name() + "/" + entity.id();
                    if (!keys.contains(key)) {
                        keys.add(key);
                    }
                }
            }
        }
        Removals removals = Removals.standard();
        List<PscCompanyOwners> result = new ArrayList<>();
        int removed = 0;
        for (Map.Entry<String, List<PscOwner>> entry : byNumber.entrySet()) {
            List<PscOwner> kept = new ArrayList<>();
            for (PscOwner owner : entry.getValue()) {
                if (removals.removed(ListSource.UK_PSC_LINKED, owner.id())) {
                    removed++;
                } else {
                    kept.add(owner);
                }
            }
            List<String> keys = records.get(entry.getKey());
            if (!kept.isEmpty() && keys != null) {
                result.add(new PscCompanyOwners(entry.getKey(), keys, kept));
            }
        }
        log.info(
                "UK PSC: owners of listed companies [companies={}, owners={}, removed={}]",
                result.size(),
                result.stream().mapToInt(c -> c.owners().size()).sum(),
                removed);
        return result;
    }

    /** The lists whose parties sit above a company, through any chain of kept companies. */
    private Set<ListSource> lists(String number, Set<String> kept, Set<String> seen) {
        Set<ListSource> lists = EnumSet.noneOf(ListSource.class);
        if (!seen.add(number)) {
            return lists;
        }
        for (Link link : controlled.getOrDefault(number, List.of())) {
            if (link.party() != null) {
                lists.add(link.party().entity().listSource());
            } else if (kept.contains(link.ownerCompany())) {
                lists.addAll(lists(link.ownerCompany(), kept, seen));
            }
        }
        return lists;
    }

    private static Instant since(LocalDate date) {
        return date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /** The download a page links to, as an address next to the page. */
    private static URI file(HttpClient client, URI page, Pattern name)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder(page)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "UK PSC: download page failed [status="
                            + response.statusCode()
                            + ", uri="
                            + page
                            + "]");
        }
        Matcher m = name.matcher(new String(response.body(), StandardCharsets.UTF_8));
        if (!m.find()) {
            throw new IOException("UK PSC: no file matching " + name + " on " + page);
        }
        return page.resolve(m.group());
    }

    private static InputStream open(HttpClient client, URI file)
            throws IOException, InterruptedException {
        HttpResponse<InputStream> response =
                client.send(
                        HttpRequest.newBuilder(file)
                                .timeout(Duration.ofMinutes(30))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/zip")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException(
                    "UK PSC: download failed [status="
                            + response.statusCode()
                            + ", uri="
                            + file
                            + "]");
        }
        return response.body();
    }

    private static BufferedReader firstEntry(InputStream zip, URI file) throws IOException {
        ZipInputStream entries = new ZipInputStream(zip);
        ZipEntry entry = entries.getNextEntry();
        while (entry != null && entry.isDirectory()) {
            entry = entries.getNextEntry();
        }
        if (entry == null) {
            throw new IOException("UK PSC: empty zip " + file);
        }
        return new BufferedReader(new InputStreamReader(entries, StandardCharsets.UTF_8), 1 << 20);
    }
}
