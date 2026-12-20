package dev.sieve.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.adb.AdbSanctionsProvider;
import dev.sieve.ingest.adconsell.AdConsellGeneralProvider;
import dev.sieve.ingest.aecabinet.AeCabinetProvider;
import dev.sieve.ingest.afdb.AfdbDebarredProvider;
import dev.sieve.ingest.alkuvendi.AlKuvendiProvider;
import dev.sieve.ingest.ar.ArRepetProvider;
import dev.sieve.ingest.ardiputados.ArDiputadosProvider;
import dev.sieve.ingest.arsenado.ArSenadoProvider;
import dev.sieve.ingest.atnationalrat.AtNationalratProvider;
import dev.sieve.ingest.au.AuDfatProvider;
import dev.sieve.ingest.au.AuListedTerroristsProvider;
import dev.sieve.ingest.au.AuSanctionedSponsorsProvider;
import dev.sieve.ingest.auact.AuActAssemblyProvider;
import dev.sieve.ingest.aunsw.AuNswParliamentProvider;
import dev.sieve.ingest.aunt.AuNtAssemblyProvider;
import dev.sieve.ingest.auparliament.AuParliamentProvider;
import dev.sieve.ingest.ausa.AuSaParliamentProvider;
import dev.sieve.ingest.autas.AuTasParliamentProvider;
import dev.sieve.ingest.auvicparl.AuVicParliamentProvider;
import dev.sieve.ingest.auwa.AuWaParliamentProvider;
import dev.sieve.ingest.azmeclis.AzMilliMajlisProvider;
import dev.sieve.ingest.aztfs.AzDomesticListProvider;
import dev.sieve.ingest.baparl.BaParliamentaryAssemblyProvider;
import dev.sieve.ingest.bdparl.BdParliamentProvider;
import dev.sieve.ingest.be.BeFodProvider;
import dev.sieve.ingest.bechamber.BeChamberProvider;
import dev.sieve.ingest.beflemish.BeFlemishParliamentProvider;
import dev.sieve.ingest.bfalp.BfLegislativeAssemblyProvider;
import dev.sieve.ingest.bgparl.BgNationalAssemblyProvider;
import dev.sieve.ingest.bhnuwab.BhNuwabProvider;
import dev.sieve.ingest.bjassemblee.BjNationalAssemblyProvider;
import dev.sieve.ingest.bodiputados.BoDiputadosProvider;
import dev.sieve.ingest.bosenado.BoSenadoProvider;
import dev.sieve.ingest.br.BrBcbProvider;
import dev.sieve.ingest.br.BrCeisProvider;
import dev.sieve.ingest.br.BrCnepProvider;
import dev.sieve.ingest.br.BrPepProvider;
import dev.sieve.ingest.br.BrSlaveLabourProvider;
import dev.sieve.ingest.br.BrTcuProvider;
import dev.sieve.ingest.brcamara.BrCamaraProvider;
import dev.sieve.ingest.brsenado.BrSenadoProvider;
import dev.sieve.ingest.bsmou.BlackSeaMouDetentionProvider;
import dev.sieve.ingest.btnc.BtNationalCouncilProvider;
import dev.sieve.ingest.bysovrep.ByCouncilOfTheRepublicProvider;
import dev.sieve.ingest.ca.CaListedTerroristsProvider;
import dev.sieve.ingest.ca.CanadaConsolidatedProvider;
import dev.sieve.ingest.cacommons.CaHouseOfCommonsProvider;
import dev.sieve.ingest.caprotocol.CaHeadsOfMissionProvider;
import dev.sieve.ingest.casenate.CaSenateProvider;
import dev.sieve.ingest.cdassembly.CdNationalAssemblyProvider;
import dev.sieve.ingest.ch.ChFinmaRulingsProvider;
import dev.sieve.ingest.ch.ChFinmaWarningListProvider;
import dev.sieve.ingest.ch.ChSecoProvider;
import dev.sieve.ingest.chparl.ChParliamentProvider;
import dev.sieve.ingest.ciassembly.CiNationalAssemblyProvider;
import dev.sieve.ingest.ciawl.CiaWorldLeadersProvider;
import dev.sieve.ingest.cisenat.CiSenateProvider;
import dev.sieve.ingest.clcamara.ClCamaraProvider;
import dev.sieve.ingest.cmassembly.CmNationalAssemblyProvider;
import dev.sieve.ingest.cmsenat.CmSenateProvider;
import dev.sieve.ingest.cnnpc.CnNpcDeputiesProvider;
import dev.sieve.ingest.cocamara.CoCamaraProvider;
import dev.sieve.ingest.cosenado.CoSenadoProvider;
import dev.sieve.ingest.cyparl.CyParliamentProvider;
import dev.sieve.ingest.cz.CzTerroristsProvider;
import dev.sieve.ingest.czpsp.CzChamberOfDeputiesProvider;
import dev.sieve.ingest.czsanctions.CzNationalSanctionsProvider;
import dev.sieve.ingest.debfv.DeBfvBannedOrganisationsProvider;
import dev.sieve.ingest.debka.BkaWantedProvider;
import dev.sieve.ingest.debr.DeBundesratProvider;
import dev.sieve.ingest.debt.DeBundestagProvider;
import dev.sieve.ingest.dkft.DkFolketingProvider;
import dev.sieve.ingest.dkpep.DkPepListProvider;
import dev.sieve.ingest.dzcouncil.DzCouncilNationProvider;
import dev.sieve.ingest.ebrd.EbrdIneligibleProvider;
import dev.sieve.ingest.ee.EeInternationalSanctionsProvider;
import dev.sieve.ingest.eeriigikogu.EeRiigikoguProvider;
import dev.sieve.ingest.eg.EgTerroristsProvider;
import dev.sieve.ingest.escongreso.EsCongresoProvider;
import dev.sieve.ingest.essenado.EsSenadoProvider;
import dev.sieve.ingest.eu.EsmaSanctionsProvider;
import dev.sieve.ingest.eu.EsmaSuspensionsProvider;
import dev.sieve.ingest.eu.EuConsolidatedProvider;
import dev.sieve.ingest.eu.EuEdesProvider;
import dev.sieve.ingest.eu.EuJournalProvider;
import dev.sieve.ingest.eu.EuSanctionsMapProvider;
import dev.sieve.ingest.eu.EuTravelBansProvider;
import dev.sieve.ingest.eucor.EuCorMembersProvider;
import dev.sieve.ingest.euparl.EuParliamentProvider;
import dev.sieve.ingest.europol.EuMostWantedProvider;
import dev.sieve.ingest.fieduskunta.FiEduskuntaProvider;
import dev.sieve.ingest.fmcongress.FmCongressProvider;
import dev.sieve.ingest.fr.FrElectedOfficialsProvider;
import dev.sieve.ingest.fr.FrTresorProvider;
import dev.sieve.ingest.gaassembly.GaNationalAssemblyProvider;
import dev.sieve.ingest.gasenat.GaSenateProvider;
import dev.sieve.ingest.ggdq.GgDisqualifiedDirectorsProvider;
import dev.sieve.ingest.ghparl.GhParliamentProvider;
import dev.sieve.ingest.gleif.GleifSanctionLinkedProvider;
import dev.sieve.ingest.gleif.GleifStateOwnedProvider;
import dev.sieve.ingest.grparl.GrParliamentProvider;
import dev.sieve.ingest.hkicac.HkIcacWantedProvider;
import dev.sieve.ingest.hklegco.HkLegcoProvider;
import dev.sieve.ingest.hkpo.HkPrincipalOfficialsProvider;
import dev.sieve.ingest.hktfs.HkCedbSanctionsProvider;
import dev.sieve.ingest.hncongreso.HnCongresoProvider;
import dev.sieve.ingest.hrsabor.HrSaborProvider;
import dev.sieve.ingest.id.IdDttotProvider;
import dev.sieve.ingest.idb.IdbSanctionsProvider;
import dev.sieve.ingest.iddpd.IdDpdProvider;
import dev.sieve.ingest.ieoir.IeOireachtasProvider;
import dev.sieve.ingest.il.IlWmdTerrorProvider;
import dev.sieve.ingest.in.InMhaOrgProvider;
import dev.sieve.ingest.in.InMhaProvider;
import dev.sieve.ingest.in.InNseDebarredProvider;
import dev.sieve.ingest.inloksabha.InLokSabhaProvider;
import dev.sieve.ingest.interpol.InterpolRedNoticesProvider;
import dev.sieve.ingest.iq.IqAmlProvider;
import dev.sieve.ingest.isalthingi.IsAlthingiProvider;
import dev.sieve.ingest.itsenato.ItSenatoProvider;
import dev.sieve.ingest.jp.JpMetiEndUserListProvider;
import dev.sieve.ingest.jp.JpMofProvider;
import dev.sieve.ingest.jpsangiin.JpSangiinProvider;
import dev.sieve.ingest.jpshugiin.JpShugiinProvider;
import dev.sieve.ingest.ke.KeFrcProvider;
import dev.sieve.ingest.kejudges.KeCourtOfAppealJudgesProvider;
import dev.sieve.ingest.kejudges.KeEmploymentLabourCourtJudgesProvider;
import dev.sieve.ingest.kejudges.KeEnvironmentLandCourtJudgesProvider;
import dev.sieve.ingest.kejudges.KeHighCourtJudgesProvider;
import dev.sieve.ingest.kenaassembly.KeNationalAssemblyProvider;
import dev.sieve.ingest.kesenate.KeSenateProvider;
import dev.sieve.ingest.kgkenesh.KgJogorkuKeneshProvider;
import dev.sieve.ingest.kimaneaba.KiManeabaProvider;
import dev.sieve.ingest.kyjudges.KyCourtOfAppealJudgesProvider;
import dev.sieve.ingest.kyjudges.KyGrandCourtJudgesProvider;
import dev.sieve.ingest.kyjudges.KyMagistratesProvider;
import dev.sieve.ingest.kzkurultai.KzKurultaiProvider;
import dev.sieve.ingest.lientsg.LiPostingViolationsProvider;
import dev.sieve.ingest.lilandtag.LiLandtagProvider;
import dev.sieve.ingest.lkparl.LkParliamentProvider;
import dev.sieve.ingest.lt.LtEntryBanProvider;
import dev.sieve.ingest.ltlpt.LtIllegalGamblingProvider;
import dev.sieve.ingest.ltseimas.LtSeimasProvider;
import dev.sieve.ingest.ltsoe.LtSoeManagersProvider;
import dev.sieve.ingest.luchd.LuChamberProvider;
import dev.sieve.ingest.lucolleges.LuMayorsAldermenProvider;
import dev.sieve.ingest.lucssf.LuCssfSanctionsProvider;
import dev.sieve.ingest.lv.LvFiuProvider;
import dev.sieve.ingest.lvsaeima.LvSaeimaProvider;
import dev.sieve.ingest.machambre.MaHouseOfRepresentativesProvider;
import dev.sieve.ingest.mc.McFundFreezingProvider;
import dev.sieve.ingest.mccn.McConseilNationalProvider;
import dev.sieve.ingest.md.MdProcurementBanProvider;
import dev.sieve.ingest.md.MdTerrorProvider;
import dev.sieve.ingest.meskupstina.MeSkupstinaProvider;
import dev.sieve.ingest.mgassembly.MgNationalAssemblyProvider;
import dev.sieve.ingest.mhnitijela.MhNitijelaProvider;
import dev.sieve.ingest.mnkhural.MnStateGreatKhuralProvider;
import dev.sieve.ingest.moassembly.MoLegislativeAssemblyProvider;
import dev.sieve.ingest.mtparl.MtParliamentProvider;
import dev.sieve.ingest.my.MyBnmAlertProvider;
import dev.sieve.ingest.my.MyScAobSanctionsProvider;
import dev.sieve.ingest.my.MyScInvestorAlertProvider;
import dev.sieve.ingest.myparl.MyParliamentProvider;
import dev.sieve.ingest.nbim.NoNbimExclusionsProvider;
import dev.sieve.ingest.ng.NgNigsacProvider;
import dev.sieve.ingest.niasamblea.NiAsambleaNacionalProvider;
import dev.sieve.ingest.niassembly.NiAssemblyProvider;
import dev.sieve.ingest.nl.NlTerrorismProvider;
import dev.sieve.ingest.nlek.NlSenateProvider;
import dev.sieve.ingest.nlpolitie.NlMostWantedProvider;
import dev.sieve.ingest.nltk.NlTweedeKamerProvider;
import dev.sieve.ingest.nostorting.NoStortingProvider;
import dev.sieve.ingest.npparl.NpParliamentProvider;
import dev.sieve.ingest.nz.NzDesignatedTerroristsProvider;
import dev.sieve.ingest.nz.NzRussiaProvider;
import dev.sieve.ingest.nzparliament.NzParliamentProvider;
import dev.sieve.ingest.ofac.OfacNonSdnProvider;
import dev.sieve.ingest.ofac.OfacSdnProvider;
import dev.sieve.ingest.paasamblea.PaAsambleaProvider;
import dev.sieve.ingest.parismou.ParisMouBannedProvider;
import dev.sieve.ingest.pecongreso.PeCongresoProvider;
import dev.sieve.ingest.phgppb.PhGppbBlacklistProvider;
import dev.sieve.ingest.phsenate.PhSenateProvider;
import dev.sieve.ingest.pkna.PkNationalAssemblyProvider;
import dev.sieve.ingest.pksenate.PkSenateProvider;
import dev.sieve.ingest.pl.PlGiifProvider;
import dev.sieve.ingest.pl.PlMswiaProvider;
import dev.sieve.ingest.pl.PlPoliceWantedProvider;
import dev.sieve.ingest.plsejm.PlSejmProvider;
import dev.sieve.ingest.plsenat.PlSenateProvider;
import dev.sieve.ingest.ps.PsTerroristsProvider;
import dev.sieve.ingest.pycongreso.PyCongresoProvider;
import dev.sieve.ingest.qa.QaNctcProvider;
import dev.sieve.ingest.qashura.QaShuraCouncilProvider;
import dev.sieve.ingest.rocdep.RoCdepProvider;
import dev.sieve.ingest.rosenat.RoSenatProvider;
import dev.sieve.ingest.rsassembly.RsNationalAssemblyProvider;
import dev.sieve.ingest.ruduma.RuStateDumaProvider;
import dev.sieve.ingest.rusovfed.RuFederationCouncilProvider;
import dev.sieve.ingest.rwparl.RwParliamentProvider;
import dev.sieve.ingest.sa.SaPcctProvider;
import dev.sieve.ingest.sashura.SaShuraProvider;
import dev.sieve.ingest.sbparl.SbParliamentProvider;
import dev.sieve.ingest.scotparl.ScottishParliamentProvider;
import dev.sieve.ingest.seriksdag.SeRiksdagProvider;
import dev.sieve.ingest.sg.SgTerroristsProvider;
import dev.sieve.ingest.sgparl.SgParliamentProvider;
import dev.sieve.ingest.si.SiBusinessRestrictionsProvider;
import dev.sieve.ingest.sidz.SiNationalAssemblyProvider;
import dev.sieve.ingest.smconsiglio.SmConsiglioProvider;
import dev.sieve.ingest.snassembly.SnNationalAssemblyProvider;
import dev.sieve.ingest.sosenate.SoSenateProvider;
import dev.sieve.ingest.srdna.SrNationalAssemblyProvider;
import dev.sieve.ingest.tdsenat.TdSenateProvider;
import dev.sieve.ingest.th.ThAmloProvider;
import dev.sieve.ingest.tjmajlis.TjMajlisiMilliProvider;
import dev.sieve.ingest.tlparlamento.TlParlamentoProvider;
import dev.sieve.ingest.tmmejlis.TmMejlisProvider;
import dev.sieve.ingest.tn.TnCnlctProvider;
import dev.sieve.ingest.tnarp.TnArpProvider;
import dev.sieve.ingest.tncnrd.TnCnrdProvider;
import dev.sieve.ingest.tokyomou.TokyoMouDetentionProvider;
import dev.sieve.ingest.tola.ToLegislativeAssemblyProvider;
import dev.sieve.ingest.tr.TrMasakProvider;
import dev.sieve.ingest.tr.TrSpkTradingBansProvider;
import dev.sieve.ingest.trtbmm.TrTbmmProvider;
import dev.sieve.ingest.ttparl.TtParliamentProvider;
import dev.sieve.ingest.tw.TwShtcProvider;
import dev.sieve.ingest.twly.TwLegislativeYuanProvider;
import dev.sieve.ingest.tzbunge.TzBungeProvider;
import dev.sieve.ingest.ua.UaGurProvider;
import dev.sieve.ingest.ua.UaSfmsProvider;
import dev.sieve.ingest.uarada.UaVerkhovnaRadaProvider;
import dev.sieve.ingest.uk.UkHmtProvider;
import dev.sieve.ingest.uk.UkProscribedProvider;
import dev.sieve.ingest.ukdq.UkDisqualifiedDirectorsProvider;
import dev.sieve.ingest.ukinvban.UkInvestmentBansProvider;
import dev.sieve.ingest.uknca.UkNcaMostWantedProvider;
import dev.sieve.ingest.ukparl.UkParliamentProvider;
import dev.sieve.ingest.un.UnConsolidatedProvider;
import dev.sieve.ingest.usbisoac.BisRequesterListProvider;
import dev.sieve.ingest.uscbp.UsCbpWroProvider;
import dev.sieve.ingest.uscftc.UsCftcEnforcementProvider;
import dev.sieve.ingest.uscongress.UsCongressProvider;
import dev.sieve.ingest.usdc.UsDcExcludedPartiesProvider;
import dev.sieve.ingest.usdea.UsDeaFugitivesProvider;
import dev.sieve.ingest.usdhs.UsUflpaEntityListProvider;
import dev.sieve.ingest.usfbi.FbiWantedProvider;
import dev.sieve.ingest.usfda.UsFdaDisqualifiedInvestigatorsProvider;
import dev.sieve.ingest.usfdic.UsFdicFailedBanksProvider;
import dev.sieve.ingest.usfed.UsFedEnforcementProvider;
import dev.sieve.ingest.usfincen.UsFincenSpecialMeasuresProvider;
import dev.sieve.ingest.usfincenea.UsFincenEnforcementProvider;
import dev.sieve.ingest.ushhs.HhsOigLeieProvider;
import dev.sieve.ingest.usice.UsIceMostWantedProvider;
import dev.sieve.ingest.usleg.UsStateLegislatorsProvider;
import dev.sieve.ingest.usmedicaid.UsArMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsCoMedicaidTerminationsProvider;
import dev.sieve.ingest.usmedicaid.UsDeSanctionedProvidersProvider;
import dev.sieve.ingest.usmedicaid.UsInMedicaidTerminationsProvider;
import dev.sieve.ingest.usmedicaid.UsKsMedicaidTerminationsProvider;
import dev.sieve.ingest.usmedicaid.UsKyMedicaidTerminationsProvider;
import dev.sieve.ingest.usmedicaid.UsMaMassHealthExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsMdSanctionedProvidersProvider;
import dev.sieve.ingest.usmedicaid.UsMiMedicaidSanctionsProvider;
import dev.sieve.ingest.usmedicaid.UsMoMedicaidSanctionsProvider;
import dev.sieve.ingest.usmedicaid.UsMtMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsNdMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsNeMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsNyOmigExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsOhMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsPaMedicheckProvider;
import dev.sieve.ingest.usmedicaid.UsScMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsTnTerminatedProvidersProvider;
import dev.sieve.ingest.usmedicaid.UsVtMedicaidExclusionsProvider;
import dev.sieve.ingest.usmedicaid.UsWaMedicaidTerminationsProvider;
import dev.sieve.ingest.usmedicaid.UsWyMedicaidExclusionsProvider;
import dev.sieve.ingest.usocc.UsOccEnforcementProvider;
import dev.sieve.ingest.usori.UsOriAdminActionsProvider;
import dev.sieve.ingest.usplum.UsPlumBookProvider;
import dev.sieve.ingest.ussam.SamExclusionsProvider;
import dev.sieve.ingest.ussec.SecHarmedInvestorsProvider;
import dev.sieve.ingest.ussec.SecLitigationReleasesProvider;
import dev.sieve.ingest.ussec.SecPauseProvider;
import dev.sieve.ingest.usss.UsSecretServiceWantedProvider;
import dev.sieve.ingest.usstate.UsStateCubaProvider;
import dev.sieve.ingest.usstate.UsStateFtoProvider;
import dev.sieve.ingest.usstate.UsStateKleptoProvider;
import dev.sieve.ingest.usstate.UsStateSeniorOfficialsProvider;
import dev.sieve.ingest.usstate.UsStateTelProvider;
import dev.sieve.ingest.ustrade.BisAntiboycottProvider;
import dev.sieve.ingest.ustrade.BisEntityListProvider;
import dev.sieve.ingest.ustrade.BisMilitaryEndUserProvider;
import dev.sieve.ingest.ustrade.UsTradeCslProvider;
import dev.sieve.ingest.uyparlamento.UyParlamentoProvider;
import dev.sieve.ingest.uzoliymajlis.UzLegislativeChamberProvider;
import dev.sieve.ingest.uzsenat.UzSenateProvider;
import dev.sieve.ingest.vuparl.VuParliamentProvider;
import dev.sieve.ingest.wikidata.WikidataPepProvider;
import dev.sieve.ingest.worldbank.WorldBankDebarredProvider;
import dev.sieve.ingest.yeparl.YeHouseOfRepresentativesProvider;
import dev.sieve.ingest.za.ZaFicProvider;
import dev.sieve.ingest.zaparliament.ZaParliamentProvider;
import dev.sieve.ingest.zmassembly.ZmNationalAssemblyProvider;
import dev.sieve.ingest.zwparl.ZwParliamentProvider;
import java.util.List;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Integration tests that verify real HTTP connections and parsing for each sanctions list provider.
 *
 * <p>These tests hit live government endpoints and require network access, so the build skips the
 * {@code integration} tag by default. Run them with:
 *
 * <pre>
 *   mvn test -pl sieve-ingest -am -Dgroups=integration -Dtest.excludedGroups=none
 * </pre>
 *
 * <p>Each test verifies:
 *
 * <ul>
 *   <li>HTTP connection succeeds (no timeouts, no TLS errors, correct status code)
 *   <li>Response body is non-empty and parseable
 *   <li>At least one entity is produced
 *   <li>Entities have valid primary names and correct list source
 * </ul>
 *
 * <p>Tests run in parallel since each provider fetches from an independent endpoint.
 */
@Tag("integration")
@Execution(ExecutionMode.CONCURRENT)
class ProviderIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(ProviderIntegrationTest.class);

    // ── OFAC SDN ────────────────────────────────────────────────────────────

    @Test
    void ofacSdn_shouldFetchAndParseEntities() throws Exception {
        var provider = new OfacSdnProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("OFAC SDN: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.OFAC_SDN);
        assertThat(entities.size()).isGreaterThan(100);
    }

    // ── OFAC Non-SDN ────────────────────────────────────────────────────────

    @Test
    void ofacNonSdn_shouldFetchAndParseEntities() throws Exception {
        var provider = new OfacNonSdnProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("OFAC Non-SDN: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.OFAC_NONSDN);
    }

    // ── US Trade CSL ────────────────────────────────────────────────────────

    @Test
    void usTradeCsl_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsTradeCslProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Trade CSL: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.US_TRADE_CSL);
    }

    @Test
    void bisEntityList_shouldFetchAndParseEntities() throws Exception {
        var provider = new BisEntityListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US BIS Entity List: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.US_BIS_ENTITY);
    }

    @Test
    void bisMilitaryEndUser_shouldFetchAndParseEntities() throws Exception {
        var provider = new BisMilitaryEndUserProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US BIS MEU: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.US_BIS_MEU);
    }

    // ── EU Consolidated ─────────────────────────────────────────────────────

    @Test
    void euConsolidated_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuConsolidatedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU Consolidated: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.EU_CONSOLIDATED);
        assertThat(entities.size()).isGreaterThan(100);
    }

    // ── EU Sanctions Map ────────────────────────────────────────────────────

    @Test
    void euSanctionsMap_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuSanctionsMapProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU Sanctions Map: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.EU_SANCTIONS_MAP);
    }

    // ── EU Travel Bans ──────────────────────────────────────────────────────

    @Test
    void euTravelBans_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuTravelBansProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU Travel Bans: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.EU_TRAVEL_BANS);
    }

    // ── EU Journal ───────────────────────────────────────────────────────────

    @Test
    void euJournal_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuJournalProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU Journal: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.EU_JOURNAL);
    }

    // ── UN Consolidated ─────────────────────────────────────────────────────

    @Test
    void unConsolidated_shouldFetchAndParseEntities() throws Exception {
        var provider = new UnConsolidatedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UN Consolidated: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.UN_CONSOLIDATED);
        assertThat(entities.size()).isGreaterThan(100);
    }

    // ── UK HMT ──────────────────────────────────────────────────────────────

    @Test
    void ukHmt_shouldFetchAndParseEntities() throws Exception {
        var provider = new UkHmtProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UK HMT: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.UK_HMT);
        assertThat(entities.size()).isGreaterThan(100);
    }

    // ── Canada Consolidated ─────────────────────────────────────────────────

    @Test
    void canadaConsolidated_shouldFetchAndParseEntities() throws Exception {
        var provider = new CanadaConsolidatedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Canada Consolidated: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.CA_CONSOLIDATED);
    }

    // ── Switzerland SECO ────────────────────────────────────────────────────

    @Test
    void chSeco_shouldFetchAndParseEntities() throws Exception {
        var provider = new ChSecoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("CH SECO: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.CH_SECO);
    }

    // ── Australia DFAT ──────────────────────────────────────────────────────

    @Test
    void auDfat_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuDfatProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("AU DFAT: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.AU_DFAT);
    }

    // ── France Trésor ───────────────────────────────────────────────────────

    @Test
    void frTresor_shouldFetchAndParseEntities() throws Exception {
        var provider = new FrTresorProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("FR Trésor: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.FR_TRESOR);
    }

    // ── Belgium FOD ─────────────────────────────────────────────────────────

    @Test
    void beFod_shouldFetchAndParseEntities() throws Exception {
        var provider = new BeFodProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BE FOD: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.BE_FOD);
    }

    // ── New Zealand Russia ──────────────────────────────────────────────────

    @Test
    void nzRussia_shouldFetchAndParseEntities() throws Exception {
        var provider = new NzRussiaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("NZ Russia: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.NZ_RUSSIA);
    }

    // ── Japan MoF ───────────────────────────────────────────────────────────

    @Test
    void jpMof_shouldFetchAndParseEntities() throws Exception {
        var provider = new JpMofProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("JP MoF: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.JP_MOF);
    }

    // ── Turkey MASAK ────────────────────────────────────────────────────────

    @Test
    void trMasak_shouldFetchAndParseEntities() throws Exception {
        var provider = new TrMasakProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("TR MASAK: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.TR_MASAK);
    }

    // ── Poland MSWiA ────────────────────────────────────────────────────────

    @Test
    void plMswia_shouldFetchAndParseEntities() throws Exception {
        var provider = new PlMswiaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("PL MSWiA: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.PL_MSWIA);
    }

    // ── Israel WMD/Terror ───────────────────────────────────────────────────

    @Test
    void ilWmdTerror_shouldFetchAndParseEntities() throws Exception {
        var provider = new IlWmdTerrorProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("IL WMD/Terror: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.IL_WMD_TERROR);
    }

    // ── Moldova Terror ──────────────────────────────────────────────────────

    @Test
    void mdTerror_shouldFetchAndParseEntities() throws Exception {
        var provider = new MdTerrorProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("MD Terror: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.MD_TERROR);
    }

    // ── Monaco Fund Freezing ────────────────────────────────────────────────

    @Test
    void mcFundFreezing_shouldFetchAndParseEntities() throws Exception {
        var provider = new McFundFreezingProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("MC Fund Freezing: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.MC_FUND_FREEZING);
    }

    // ── Ukraine NSDC ────────────────────────────────────────────────────────

    @Test
    @Disabled("UA NSDC requires API key (SIEVE_NSDC_API_KEY) — excluded until key is obtained")
    void uaNsdc_shouldFetchAndParseEntities() throws Exception {
        var provider = new dev.sieve.ingest.ua.UaNsdcProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UA NSDC: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.UA_NSDC);
    }

    // ── Qatar NCTC ──────────────────────────────────────────────────────────

    @Test
    void qaNctc_shouldFetchAndParseEntities() throws Exception {
        var provider = new QaNctcProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("QA NCTC: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.QA_NCTC);
        assertThat(entities.size()).isGreaterThan(100);
    }

    // ── South Africa FIC ────────────────────────────────────────────────────

    @Test
    void zaFic_shouldFetchAndParseEntities() throws Exception {
        var provider = new ZaFicProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("ZA FIC: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.ZA_FIC);
    }

    // ── Latvia FIU ──────────────────────────────────────────────────────────

    @Test
    void lvFiu_shouldFetchAndParseEntities() throws Exception {
        var provider = new LvFiuProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("LV FIU: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.LV_FIU);
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    /**
     * Asserts invariants that should hold for every entity from every provider: correct list
     * source, non-null primary name with non-blank full name, non-null id.
     */
    private static void assertCommonInvariants(
            List<SanctionedEntity> entities, ListSource expectedSource) {
        for (SanctionedEntity entity : entities) {
            assertThat(entity.listSource())
                    .as("listSource for entity %s", entity.id())
                    .isEqualTo(expectedSource);
            assertThat(entity.id()).as("id must not be null").isNotNull();
            assertThat(entity.primaryName())
                    .as("primaryName for entity %s", entity.id())
                    .isNotNull();
            assertThat(entity.primaryName().fullName())
                    .as("fullName for entity %s", entity.id())
                    .isNotBlank();
        }
    }

    @Test
    void arRepet_shouldFetchAndParseEntities() throws Exception {
        var provider = new ArRepetProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("AR RePET: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.AR_REPET);
    }

    @Test
    void inMha_shouldFetchAndParseEntities() throws Exception {
        var provider = new InMhaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("IN MHA: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.IN_MHA);
    }

    @Test
    void inMhaOrg_shouldFetchAndParseEntities() throws Exception {
        var provider = new InMhaOrgProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("IN MHA Organisations: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.IN_MHA_ORG);
    }

    @Test
    void fbiWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new FbiWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US FBI Wanted: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.US_FBI_WANTED);
    }

    @Test
    void euMostWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuMostWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU Most Wanted: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.EU_MOST_WANTED);
    }

    @Test
    void worldBankDebarred_shouldFetchAndParseEntities() throws Exception {
        var provider = new WorldBankDebarredProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("World Bank Debarred: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.WB_DEBARRED);
    }

    @Test
    void hhsOigLeie_shouldFetchAndParseEntities() throws Exception {
        var provider = new HhsOigLeieProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US HHS-OIG LEIE: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(50_000);
        assertCommonInvariants(entities, ListSource.US_HHS_LEIE);
    }

    @Test
    void twShtc_shouldFetchAndParseEntities() throws Exception {
        var provider = new TwShtcProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("TW SHTC: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(5_000);
        assertCommonInvariants(entities, ListSource.TW_SHTC);
    }

    @Test
    void caListedTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new CaListedTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("CA listed terrorists: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(50);
        assertCommonInvariants(entities, ListSource.CA_LISTED_TERRORISTS);
    }

    @Test
    void nlTerrorism_shouldFetchAndParseEntities() throws Exception {
        var provider = new NlTerrorismProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("NL terrorism list: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(50);
        assertCommonInvariants(entities, ListSource.NL_TERRORISM);
    }

    @Test
    void saPcct_shouldFetchAndParseEntities() throws Exception {
        var provider = new SaPcctProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("SA PCCT: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(100);
        assertCommonInvariants(entities, ListSource.SA_PCCT);
    }

    @Test
    void iqAml_shouldFetchAndParseEntities() throws Exception {
        var provider = new IqAmlProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("IQ AML: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(1_000);
        assertCommonInvariants(entities, ListSource.IQ_AML);
    }

    @Test
    void ltEntryBan_shouldFetchAndParseEntities() throws Exception {
        var provider = new LtEntryBanProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("LT entry bans: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(100);
        assertCommonInvariants(entities, ListSource.LT_ENTRY_BAN);
    }

    @Test
    void brSlaveLabour_shouldFetchAndParseEntities() throws Exception {
        var provider = new BrSlaveLabourProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR slave labour register: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThan(100);
        assertCommonInvariants(entities, ListSource.BR_SLAVE_LABOUR);
    }

    @Test
    void wikidataPep_shouldFetchAndParseEntities() throws Exception {
        var provider = new WikidataPepProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Wikidata PEPs: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.WIKIDATA_PEP);
    }

    @Test
    void gleifStateOwned_shouldFetchAndParseEntities() throws Exception {
        var provider = new GleifStateOwnedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("GLEIF state-owned: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.GLEIF_STATE_OWNED);
    }

    @Test
    void gleifSanctionLinked_shouldFetchAndParseEntities() throws Exception {
        var provider = new GleifSanctionLinkedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("GLEIF sanction-linked: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.GLEIF_SANCTION_LINKED);
    }

    @Test
    void plGiif_shouldFetchAndParseEntities() throws Exception {
        var provider = new PlGiifProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("PL GIIF Restrictive Measures: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1);
        assertCommonInvariants(entities, ListSource.PL_GIIF);
    }

    @Test
    void ukProscribed_shouldFetchAndParseEntities() throws Exception {
        var provider = new UkProscribedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UK Proscribed Organisations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(60);
        assertCommonInvariants(entities, ListSource.UK_PROSCRIBED);
    }

    @Test
    void auListedTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuListedTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("AU Listed Terrorist Organisations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.AU_LISTED_TERRORISTS);
    }

    @Test
    void nzDesignatedTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new NzDesignatedTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("NZ Designated Terrorist Entities: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.NZ_DESIGNATED_TERRORISTS);
    }

    @Test
    void brCeis_shouldFetchAndParseEntities() throws Exception {
        var provider = new BrCeisProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR CEIS: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.BR_CEIS);
    }

    @Test
    void ukDisqualifiedDirectors_shouldFetchAndParseEntities() throws Exception {
        var provider = new UkDisqualifiedDirectorsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UK Disqualified Directors: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5000);
        assertCommonInvariants(entities, ListSource.UK_DISQUALIFIED_DIRECTORS);
    }

    @Test
    void czTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new CzTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("CZ Terrorist List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(40);
        assertCommonInvariants(entities, ListSource.CZ_TERRORISTS);
    }

    @Test
    void usSamExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new SamExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US SAM Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10000);
        assertCommonInvariants(entities, ListSource.US_SAM_EXCLUSIONS);
    }

    @Test
    void usStateFto_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsStateFtoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US State FTO: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(60);
        assertCommonInvariants(entities, ListSource.US_STATE_FTO);
    }

    @Test
    void usStateTel_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsStateTelProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US State TEL: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(40);
        assertCommonInvariants(entities, ListSource.US_STATE_TEL);
    }

    @Test
    void jpMetiEndUserList_shouldFetchAndParseEntities() throws Exception {
        var provider = new JpMetiEndUserListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("JP METI End User List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.JP_METI_EUL);
    }

    @Test
    void brCnep_shouldFetchAndParseEntities() throws Exception {
        var provider = new BrCnepProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR CNEP: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.BR_CNEP);
    }

    @Test
    void brTcuInidoneos_shouldFetchAndParseEntities() throws Exception {
        var provider = BrTcuProvider.inidoneos();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR TCU Inidoneos: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.BR_TCU_INIDONEOS);
    }

    @Test
    void brTcuInabilitados_shouldFetchAndParseEntities() throws Exception {
        var provider = BrTcuProvider.inabilitados();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR TCU Inabilitados: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.BR_TCU_INABILITADOS);
    }

    @Test
    void euEsmaSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new EsmaSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU ESMA Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.EU_ESMA_SANCTIONS);
    }

    @Test
    void euEsmaSuspensions_shouldFetchAndParseEntities() throws Exception {
        var provider = new EsmaSuspensionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU ESMA Suspensions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.EU_ESMA_SUSPENSIONS);
    }

    @Test
    void uaGur_shouldFetchAndParseEntities() throws Exception {
        var provider = new UaGurProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UA GUR War and Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(3000);
        assertCommonInvariants(entities, ListSource.UA_GUR);
    }

    @Test
    void idbSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new IdbSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("IDB Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.IDB_SANCTIONS);
    }

    @Test
    void keFrc_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeFrcProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("KE FRC: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5);
        assertCommonInvariants(entities, ListSource.KE_FRC);
    }

    @Test
    void ngNigsac_shouldFetchAndParseEntities() throws Exception {
        var provider = new NgNigsacProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("NG NIGSAC: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.NG_NIGSAC);
    }

    @Test
    void idDttot_shouldFetchAndParseEntities() throws Exception {
        var provider = new IdDttotProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("ID DTTOT: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.ID_DTTOT);
    }

    @Test
    void tnCnlct_shouldFetchAndParseEntities() throws Exception {
        var provider = new TnCnlctProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("TN CNLCT: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.TN_CNLCT);
    }

    @Test
    void thAmlo_shouldFetchAndParseEntities() throws Exception {
        var provider = new ThAmloProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("TH AMLO: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.TH_AMLO);
    }

    @Test
    void auSanctionedSponsors_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuSanctionedSponsorsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("AU Sanctioned Sponsors: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.AU_SANCTIONED_SPONSORS);
    }

    @Test
    void inNseDebarred_shouldFetchAndParseEntities() throws Exception {
        var provider = new InNseDebarredProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("IN NSE Debarred: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(3000);
        assertCommonInvariants(entities, ListSource.IN_NSE_DEBARRED);
    }

    @Test
    void chFinmaWarning_shouldFetchAndParseEntities() throws Exception {
        var provider = new ChFinmaWarningListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("CH FINMA Warning List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1500);
        assertCommonInvariants(entities, ListSource.CH_FINMA_WARNING);
    }

    @Test
    void trSpkTradingBans_shouldFetchAndParseEntities() throws Exception {
        var provider = new TrSpkTradingBansProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("TR SPK Trading Bans: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.TR_SPK_TRADING_BANS);
    }

    @Test
    void plPoliceWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new PlPoliceWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("PL Police Wanted: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20000);
        assertCommonInvariants(entities, ListSource.PL_POLICE_WANTED);
    }

    @Test
    void ukParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new UkParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UK Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.UK_PARLIAMENT);
    }

    @Test
    void ciaWorldLeaders_shouldFetchAndParseEntities() throws Exception {
        var provider = new CiaWorldLeadersProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("CIA World Leaders: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(2000);
        assertCommonInvariants(entities, ListSource.CIA_WORLD_LEADERS);
    }

    @Test
    void usStateLegislators_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsStateLegislatorsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US State Legislators: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5000);
        assertCommonInvariants(entities, ListSource.US_STATE_LEGISLATORS);
    }

    @Test
    void frElectedOfficials_shouldFetchAndParseEntities() throws Exception {
        var provider = new FrElectedOfficialsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("FR Elected Officials: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(30000);
        assertCommonInvariants(entities, ListSource.FR_ELECTED_OFFICIALS);
    }

    @Test
    void brPep_shouldFetchAndParseEntities() throws Exception {
        var provider = new BrPepProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR PEP: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50000);
        assertCommonInvariants(entities, ListSource.BR_PEP);
    }

    @Test
    void usCongress_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsCongressProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Congress Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.US_CONGRESS);
    }

    @Test
    void euParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("European Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(600);
        assertCommonInvariants(entities, ListSource.EU_PARLIAMENT);
    }

    @Test
    void usUflpaEntityList_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsUflpaEntityListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US UFLPA Entity List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.US_UFLPA_ENTITY_LIST);
    }

    @Test
    void deBundestag_shouldFetchAndParseEntities() throws Exception {
        var provider = new DeBundestagProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("German Bundestag Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.DE_BUNDESTAG);
    }

    @Test
    void caHouseOfCommons_shouldFetchAndParseEntities() throws Exception {
        var provider = new CaHouseOfCommonsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Canada House of Commons Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.CA_HOUSE_OF_COMMONS);
    }

    @Test
    void uaVerkhovnaRada_shouldFetchAndParseEntities() throws Exception {
        var provider = new UaVerkhovnaRadaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Ukraine Verkhovna Rada Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(350);
        assertCommonInvariants(entities, ListSource.UA_VERKHOVNA_RADA);
    }

    @Test
    void plSejm_shouldFetchAndParseEntities() throws Exception {
        var provider = new PlSejmProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Poland Sejm Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(450);
        assertCommonInvariants(entities, ListSource.PL_SEJM);
    }

    @Test
    void noStorting_shouldFetchAndParseEntities() throws Exception {
        var provider = new NoStortingProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Norway Storting Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.NO_STORTING);
    }

    @Test
    void ltSeimas_shouldFetchAndParseEntities() throws Exception {
        var provider = new LtSeimasProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Lithuania Seimas Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(130);
        assertCommonInvariants(entities, ListSource.LT_SEIMAS);
    }

    @Test
    void chParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new ChParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Switzerland Federal Assembly and Federal Council Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(230);
        assertCommonInvariants(entities, ListSource.CH_PARLIAMENT);
    }

    @Test
    void nlTweedeKamer_shouldFetchAndParseEntities() throws Exception {
        var provider = new NlTweedeKamerProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Netherlands House of Representatives Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.NL_TWEEDE_KAMER);
    }

    @Test
    void brCamara_shouldFetchAndParseEntities() throws Exception {
        var provider = new BrCamaraProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Brazil Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(480);
        assertCommonInvariants(entities, ListSource.BR_CAMARA);
    }

    @Test
    void dkFolketing_shouldFetchAndParseEntities() throws Exception {
        var provider = new DkFolketingProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Denmark Folketing Members and Ministers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.DK_FOLKETING);
    }

    @Test
    void seRiksdag_shouldFetchAndParseEntities() throws Exception {
        var provider = new SeRiksdagProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Sweden Riksdag Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(320);
        assertCommonInvariants(entities, ListSource.SE_RIKSDAG);
    }

    @Test
    void ieOireachtas_shouldFetchAndParseEntities() throws Exception {
        var provider = new IeOireachtasProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Ireland Oireachtas Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.IE_OIREACHTAS);
    }

    @Test
    void clCamara_shouldFetchAndParseEntities() throws Exception {
        var provider = new ClCamaraProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Chile Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.CL_CAMARA);
    }

    @Test
    void czChamberOfDeputies_shouldFetchAndParseEntities() throws Exception {
        var provider = new CzChamberOfDeputiesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Czech Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(190);
        assertCommonInvariants(entities, ListSource.CZ_CHAMBER_OF_DEPUTIES);
    }

    @Test
    void brSenado_shouldFetchAndParseEntities() throws Exception {
        var provider = new BrSenadoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Brazil Federal Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(70);
        assertCommonInvariants(entities, ListSource.BR_SENADO);
    }

    @Test
    void isAlthingi_shouldFetchAndParseEntities() throws Exception {
        var provider = new IsAlthingiProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Iceland Althingi Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(60);
        assertCommonInvariants(entities, ListSource.IS_ALTHINGI);
    }

    @Test
    void twLegislativeYuan_shouldFetchAndParseEntities() throws Exception {
        var provider = new TwLegislativeYuanProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Taiwan Legislative Yuan Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.TW_LEGISLATIVE_YUAN);
    }

    @Test
    void beChamber_shouldFetchAndParseEntities() throws Exception {
        var provider = new BeChamberProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Belgian Chamber of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.BE_CHAMBER);
    }

    @Test
    void arSenado_shouldFetchAndParseEntities() throws Exception {
        var provider = new ArSenadoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Argentina National Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(60);
        assertCommonInvariants(entities, ListSource.AR_SENADO);
    }

    @Test
    void jpShugiin_shouldFetchAndParseEntities() throws Exception {
        var provider = new JpShugiinProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Japan House of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(400);
        assertCommonInvariants(entities, ListSource.JP_SHUGIIN);
    }

    @Test
    void jpSangiin_shouldFetchAndParseEntities() throws Exception {
        var provider = new JpSangiinProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Japan House of Councillors Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(220);
        assertCommonInvariants(entities, ListSource.JP_SANGIIN);
    }

    @Test
    void hrSabor_shouldFetchAndParseEntities() throws Exception {
        var provider = new HrSaborProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Croatian Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.HR_SABOR);
    }

    @Test
    void bgNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new BgNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Bulgaria National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(220);
        assertCommonInvariants(entities, ListSource.BG_NATIONAL_ASSEMBLY);
    }

    @Test
    void eeRiigikogu_shouldFetchAndParseEntities() throws Exception {
        var provider = new EeRiigikoguProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Estonia Riigikogu Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(95);
        assertCommonInvariants(entities, ListSource.EE_RIIGIKOGU);
    }

    @Test
    void luChamber_shouldFetchAndParseEntities() throws Exception {
        var provider = new LuChamberProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Luxembourg Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(55);
        assertCommonInvariants(entities, ListSource.LU_CHAMBER);
    }

    @Test
    void roSenat_shouldFetchAndParseEntities() throws Exception {
        var provider = new RoSenatProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Romania Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(120);
        assertCommonInvariants(entities, ListSource.RO_SENAT);
    }

    @Test
    void niAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new NiAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Northern Ireland Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(80);
        assertCommonInvariants(entities, ListSource.NI_ASSEMBLY);
    }

    @Test
    void rsAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new RsNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Serbia National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.RS_NATIONAL_ASSEMBLY);
    }

    @Test
    void keNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kenya National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.KE_NATIONAL_ASSEMBLY);
    }

    @Test
    void scottishParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new ScottishParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Scottish Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(110);
        assertCommonInvariants(entities, ListSource.GB_SCOTTISH_PARLIAMENT);
    }

    @Test
    void keSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kenya Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(57);
        assertCommonInvariants(entities, ListSource.KE_SENATE);
    }

    @Test
    void baParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new BaParliamentaryAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Bosnia and Herzegovina House of Representatives Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(36);
        assertCommonInvariants(entities, ListSource.BA_PARLIAMENT);
    }

    @Test
    void itSenato_shouldFetchAndParseEntities() throws Exception {
        var provider = new ItSenatoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Italy Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(175);
        assertCommonInvariants(entities, ListSource.IT_SENATO);
    }

    @Test
    void coSenado_shouldFetchAndParseEntities() throws Exception {
        var provider = new CoSenadoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Colombia Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(92);
        assertCommonInvariants(entities, ListSource.CO_SENADO);
    }

    @Test
    void boDiputados_shouldFetchAndParseEntities() throws Exception {
        var provider = new BoDiputadosProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Bolivia Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(220);
        assertCommonInvariants(entities, ListSource.BO_DIPUTADOS);
    }

    @Test
    void usOccEnforcement_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsOccEnforcementProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US OCC Enforcement Actions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(3500);
        assertCommonInvariants(entities, ListSource.US_OCC_ENFORCEMENT);
    }

    @Test
    void usFedEnforcement_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsFedEnforcementProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Federal Reserve Enforcement Actions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(2000);
        assertCommonInvariants(entities, ListSource.US_FED_ENFORCEMENT);
    }

    @Test
    void interpolRed_shouldFetchAndParseEntities() throws Exception {
        var provider = new InterpolRedNoticesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("INTERPOL Red Notices: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5000);
        assertCommonInvariants(entities, ListSource.INTERPOL_RED);
    }

    @Test
    void usPaMedicheck_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsPaMedicheckProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Pennsylvania Medicheck List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5000);
        assertCommonInvariants(entities, ListSource.US_PA_MEDICHECK);
    }

    @Test
    void usArMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsArMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Arkansas Excluded Provider List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1800);
        assertCommonInvariants(entities, ListSource.US_AR_MEDICAID_EXCLUSIONS);
    }

    @Test
    void inLokSabha_shouldFetchAndParseEntities() throws Exception {
        var provider = new InLokSabhaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("India Lok Sabha Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(700);
        assertCommonInvariants(entities, ListSource.IN_LOK_SABHA);
    }

    @Test
    void usNyOmigExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsNyOmigExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US New York OMIG Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(7000);
        assertCommonInvariants(entities, ListSource.US_NY_OMIG_EXCLUSIONS);
    }

    @Test
    void usKyMedicaidTerminations_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsKyMedicaidTerminationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Kentucky Medicaid Terminations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.US_KY_MEDICAID_TERMINATIONS);
    }

    @Test
    void usMdSanctionedProviders_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsMdSanctionedProvidersProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Maryland Sanctioned Providers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1300);
        assertCommonInvariants(entities, ListSource.US_MD_SANCTIONED_PROVIDERS);
    }

    @Test
    void adbSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new AdbSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("ADB Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.ADB_SANCTIONS);
    }

    @Test
    void afdbDebarred_shouldFetchAndParseEntities() throws Exception {
        var provider = new AfdbDebarredProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("AfDB Debarred: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.AFDB_DEBARRED);
    }

    @Test
    void brBcbDisqualified_shouldFetchAndParseEntities() throws Exception {
        var provider = BrBcbProvider.disqualified();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR BCB Disqualified: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.BR_BCB_DISQUALIFIED);
    }

    @Test
    void brBcbProhibited_shouldFetchAndParseEntities() throws Exception {
        var provider = BrBcbProvider.prohibited();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BR BCB Prohibited: fetched {} entities", entities.size());
        assertThat(entities).isNotEmpty();
        assertCommonInvariants(entities, ListSource.BR_BCB_PROHIBITED);
    }

    @Test
    void uaSfms_shouldFetchAndParseEntities() throws Exception {
        var provider = new UaSfmsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("UA SFMS: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.UA_SFMS);
    }

    @Test
    void egTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new EgTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EG Terrorists: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.EG_TERRORISTS);
    }

    @Test
    void deBka_shouldFetchAndParseEntities() throws Exception {
        var provider = new BkaWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("BKA wanted: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.DE_BKA_WANTED);
    }

    @Test
    void nlMostWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new NlMostWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Politie most wanted: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(15);
        assertCommonInvariants(entities, ListSource.NL_MOST_WANTED);
    }

    @Test
    void usStateCuba_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsStateCubaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US State Cuba lists: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.US_STATE_CUBA);
    }

    @Test
    void usStateKlepto_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsStateKleptoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US State anti-kleptocracy listings: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(400);
        assertCommonInvariants(entities, ListSource.US_STATE_KLEPTO);
    }

    @Test
    void usSecPause_shouldFetchAndParseEntities() throws Exception {
        var provider = new SecPauseProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US SEC PAUSE: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1500);
        assertCommonInvariants(entities, ListSource.US_SEC_PAUSE);
    }

    @Test
    void usSecHarmedInvestors_shouldFetchAndParseEntities() throws Exception {
        var provider = new SecHarmedInvestorsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US SEC Distributions to Harmed Investors: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.US_SEC_HARMED_INVESTORS);
    }

    @Test
    void myBnmAlert_shouldFetchAndParseEntities() throws Exception {
        var provider = new MyBnmAlertProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("MY BNM Financial Consumer Alert List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.MY_BNM_ALERT);
    }

    @Test
    void siBusinessRestrictions_shouldFetchAndParseEntities() throws Exception {
        var provider = new SiBusinessRestrictionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("SI KPK Business Restrictions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(3000);
        assertCommonInvariants(entities, ListSource.SI_BUSINESS_RESTRICTIONS);
    }

    @Test
    void usMtMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsMtMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Montana Medicaid Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(120);
        assertCommonInvariants(entities, ListSource.US_MT_MEDICAID_EXCLUSIONS);
    }

    @Test
    void usVtMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsVtMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Vermont Medicaid Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.US_VT_MEDICAID_EXCLUSIONS);
    }

    @Test
    void usWaMedicaidTerminations_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsWaMedicaidTerminationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Washington Medicaid Terminations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.US_WA_MEDICAID_TERMINATIONS);
    }

    @Test
    void usMoMedicaidSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsMoMedicaidSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Missouri Medicaid Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.US_MO_MEDICAID_SANCTIONS);
    }

    @Test
    void usMiMedicaidSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsMiMedicaidSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Michigan Sanctioned Provider List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(3000);
        assertCommonInvariants(entities, ListSource.US_MI_MEDICAID_SANCTIONS);
    }

    @Test
    void usPlumBook_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsPlumBookProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US PLUM Policy and Supporting Positions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5000);
        assertCommonInvariants(entities, ListSource.US_PLUM_BOOK);
    }

    @Test
    void esCongreso_shouldFetchAndParseEntities() throws Exception {
        var provider = new EsCongresoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Spain Congress of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.ES_CONGRESO);
    }

    @Test
    void esSenado_shouldFetchAndParseEntities() throws Exception {
        var provider = new EsSenadoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Spain Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.ES_SENADO);
    }

    @Test
    void roCdep_shouldFetchAndParseEntities() throws Exception {
        var provider = new RoCdepProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Romania Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.RO_CDEP);
    }

    @Test
    void lvSaeima_shouldFetchAndParseEntities() throws Exception {
        var provider = new LvSaeimaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Latvia Saeima Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(95);
        assertCommonInvariants(entities, ListSource.LV_SAEIMA);
    }

    @Test
    void grParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new GrParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Hellenic Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(280);
        assertCommonInvariants(entities, ListSource.GR_PARLIAMENT);
    }

    @Test
    void fiEduskunta_shouldFetchAndParseEntities() throws Exception {
        var provider = new FiEduskuntaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Finland Eduskunta Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(195);
        assertCommonInvariants(entities, ListSource.FI_EDUSKUNTA);
    }

    @Test
    void mtParlament_shouldFetchAndParseEntities() throws Exception {
        var provider = new MtParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Malta Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(65);
        assertCommonInvariants(entities, ListSource.MT_PARLAMENT);
    }

    @Test
    void cyParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new CyParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Cyprus House of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.CY_PARLIAMENT);
    }

    @Test
    void siDz_shouldFetchAndParseEntities() throws Exception {
        var provider = new SiNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Slovenia National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(85);
        assertCommonInvariants(entities, ListSource.SI_DZ);
    }

    @Test
    void zaParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new ZaParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("South Africa Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(400);
        assertCommonInvariants(entities, ListSource.ZA_PARLIAMENT);
    }

    @Test
    void arDiputados_shouldFetchAndParseEntities() throws Exception {
        var provider = new ArDiputadosProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Argentina Chamber of Deputies Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.AR_DIPUTADOS);
    }

    @Test
    void nzParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new NzParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("New Zealand Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.NZ_PARLIAMENT);
    }

    @Test
    void auParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Australia Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.AU_PARLIAMENT);
    }

    @Test
    void phSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new PhSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Philippines Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.PH_SENATE);
    }

    @Test
    void ebrdIneligible_shouldFetchAndParseEntities() throws Exception {
        var provider = new EbrdIneligibleProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EBRD Ineligible Entities: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.EBRD_INELIGIBLE);
    }

    @Test
    void myScInvestorAlert_shouldFetchAndParseEntities() throws Exception {
        var provider = new MyScInvestorAlertProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("MY SC Investor Alert List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1000);
        assertCommonInvariants(entities, ListSource.MY_SC_INVESTOR_ALERT);
    }

    @Test
    void myScAob_shouldFetchAndParseEntities() throws Exception {
        var provider = new MyScAobSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("MY SC AOB Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(40);
        assertCommonInvariants(entities, ListSource.MY_SC_AOB);
    }

    @Test
    void eeInternationalSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new EeInternationalSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EE Government Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.EE_INTERNATIONAL_SANCTIONS);
    }

    @Test
    void usCbpWro_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsCbpWroProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "US CBP Withhold Release Orders and Findings: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(40);
        assertCommonInvariants(entities, ListSource.US_CBP_WRO);
    }

    @Test
    void parisMouBanned_shouldFetchAndParseEntities() throws Exception {
        var provider = new ParisMouBannedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Paris MoU Banned Ships: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.PARIS_MOU_BANNED);
    }

    @Test
    void tokyoMouDetention_shouldFetchAndParseEntities() throws Exception {
        var provider = new TokyoMouDetentionProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Tokyo MoU Detention List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.TOKYO_MOU_DETENTION);
    }

    @Test
    void blackSeaMouDetention_shouldFetchAndParseEntities() throws Exception {
        var provider = new BlackSeaMouDetentionProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Black Sea MoU Detention List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.BLACK_SEA_MOU_DETENTION);
    }

    @Test
    void atNationalrat_shouldFetchAndParseEntities() throws Exception {
        var provider = new AtNationalratProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Austria Nationalrat Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.AT_NATIONALRAT);
    }

    @Test
    void trTbmm_shouldFetchAndParseEntities() throws Exception {
        var provider = new TrTbmmProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Türkiye Grand National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.TR_TBMM);
    }

    @Test
    void coCamara_shouldFetchAndParseEntities() throws Exception {
        var provider = new CoCamaraProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Colombia Chamber of Representatives Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.CO_CAMARA);
    }

    @Test
    void caSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new CaSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Canada Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(80);
        assertCommonInvariants(entities, ListSource.CA_SENATE);
    }

    @Test
    void phGppbBlacklist_shouldFetchAndParseEntities() throws Exception {
        var provider = new PhGppbBlacklistProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Philippines GPPB Blacklist: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(78);
        assertCommonInvariants(entities, ListSource.PH_GPPB_BLACKLIST);
    }

    @Test
    void usDcExcludedParties_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsDcExcludedPartiesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US DC Excluded Parties List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(18);
        assertCommonInvariants(entities, ListSource.US_DC_EXCLUDED_PARTIES);
    }

    @Test
    void usFdaDisqualifiedInvestigators_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsFdaDisqualifiedInvestigatorsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "US FDA Disqualified Clinical Investigators: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(125);
        assertCommonInvariants(entities, ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS);
    }

    @Test
    void bisAntiboycott_shouldFetchAndParseEntities() throws Exception {
        var provider = new BisAntiboycottProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US BIS Antiboycott Violations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(70);
        assertCommonInvariants(entities, ListSource.US_BIS_ANTIBOYCOTT);
    }

    @Test
    void noNbimExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new NoNbimExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Norway NBIM Excluded Companies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.NO_NBIM_EXCLUSIONS);
    }

    @Test
    void usFincenSpecialMeasures_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsFincenSpecialMeasuresProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US FinCEN Special Measures: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(15);
        assertCommonInvariants(entities, ListSource.US_FINCEN_SPECIAL_MEASURES);
    }

    @Test
    void pyCongreso_shouldFetchAndParseEntities() throws Exception {
        var provider = new PyCongresoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Paraguay Congress Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(700);
        assertCommonInvariants(entities, ListSource.PY_CONGRESO);
    }

    @Test
    void hnCongreso_shouldFetchAndParseEntities() throws Exception {
        var provider = new HnCongresoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Honduras National Congress Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(180);
        assertCommonInvariants(entities, ListSource.HN_CONGRESO);
    }

    @Test
    void mnStateGreatKhural_shouldFetchAndParseEntities() throws Exception {
        var provider = new MnStateGreatKhuralProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Mongolia State Great Khural Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(88);
        assertCommonInvariants(entities, ListSource.MN_STATE_GREAT_KHURAL);
    }

    @Test
    void kgJogorkuKenesh_shouldFetchAndParseEntities() throws Exception {
        var provider = new KgJogorkuKeneshProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kyrgyzstan Jogorku Kenesh Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(63);
        assertCommonInvariants(entities, ListSource.KG_JOGORKU_KENESH);
    }

    @Test
    void uzSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new UzSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Uzbekistan Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(42);
        assertCommonInvariants(entities, ListSource.UZ_SENATE);
    }

    @Test
    void alKuvendi_shouldFetchAndParseEntities() throws Exception {
        var provider = new AlKuvendiProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Albania Kuvendi Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(98);
        assertCommonInvariants(entities, ListSource.AL_KUVENDI);
    }

    @Test
    void meSkupstina_shouldFetchAndParseEntities() throws Exception {
        var provider = new MeSkupstinaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Montenegro Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(85);
        assertCommonInvariants(entities, ListSource.ME_SKUPSTINA);
    }

    @Test
    void uzLegislativeChamber_shouldFetchAndParseEntities() throws Exception {
        var provider = new UzLegislativeChamberProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Uzbekistan Legislative Chamber Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(100);
        assertCommonInvariants(entities, ListSource.UZ_LEGISLATIVE_CHAMBER);
    }

    @Test
    void btNationalCouncil_shouldFetchAndParseEntities() throws Exception {
        var provider = new BtNationalCouncilProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Bhutan National Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.BT_NATIONAL_COUNCIL);
    }

    @Test
    void mgNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new MgNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Madagascar National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(120);
        assertCommonInvariants(entities, ListSource.MG_NATIONAL_ASSEMBLY);
    }

    @Test
    void cdNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new CdNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("DR Congo National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(390);
        assertCommonInvariants(entities, ListSource.CD_NATIONAL_ASSEMBLY);
    }

    @Test
    void maHouseOfRepresentatives_shouldFetchAndParseEntities() throws Exception {
        var provider = new MaHouseOfRepresentativesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Morocco House of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(275);
        assertCommonInvariants(entities, ListSource.MA_HOUSE_OF_REPRESENTATIVES);
    }

    @Test
    void auVicParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuVicParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Parliament of Victoria Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(90);
        assertCommonInvariants(entities, ListSource.AU_VIC_PARLIAMENT);
    }

    @Test
    void peCongreso_shouldFetchAndParseEntities() throws Exception {
        var provider = new PeCongresoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Peru Congress Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(98);
        assertCommonInvariants(entities, ListSource.PE_CONGRESO);
    }

    @Test
    void pkSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new PkSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Pakistan Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(66);
        assertCommonInvariants(entities, ListSource.PK_SENATE);
    }

    @Test
    void niAsambleaNacional_shouldFetchAndParseEntities() throws Exception {
        var provider = new NiAsambleaNacionalProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Nicaragua National Assembly Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(63);
        assertCommonInvariants(entities, ListSource.NI_ASAMBLEA_NACIONAL);
    }

    @Test
    void bjNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new BjNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Benin National Assembly Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(76);
        assertCommonInvariants(entities, ListSource.BJ_NATIONAL_ASSEMBLY);
    }

    @Test
    void srNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new SrNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Suriname National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(36);
        assertCommonInvariants(entities, ListSource.SR_NATIONAL_ASSEMBLY);
    }

    @Test
    void kiManeaba_shouldFetchAndParseEntities() throws Exception {
        var provider = new KiManeabaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kiribati Maneaba ni Maungatabu Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(31);
        assertCommonInvariants(entities, ListSource.KI_MANEABA);
    }

    @Test
    void tnCnrd_shouldFetchAndParseEntities() throws Exception {
        var provider = new TnCnrdProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Tunisia National Council of Regions and Districts Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(54);
        assertCommonInvariants(entities, ListSource.TN_CNRD);
    }

    @Test
    void hkLegco_shouldFetchAndParseEntities() throws Exception {
        var provider = new HkLegcoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Hong Kong Legislative Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(80);
        assertCommonInvariants(entities, ListSource.HK_LEGCO);
    }

    @Test
    void auNswParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuNswParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Australia New South Wales Parliament Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(120);
        assertCommonInvariants(entities, ListSource.AU_NSW_PARLIAMENT);
    }

    @Test
    void auSaParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuSaParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Australia South Australian Parliament Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(60);
        assertCommonInvariants(entities, ListSource.AU_SA_PARLIAMENT);
    }

    @Test
    void auActAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuActAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Australia ACT Legislative Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.AU_ACT_ASSEMBLY);
    }

    @Test
    void auNtAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuNtAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Australia Northern Territory Legislative Assembly Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.AU_NT_ASSEMBLY);
    }

    @Test
    void auTasParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuTasParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Australia Tasmanian Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(45);
        assertCommonInvariants(entities, ListSource.AU_TAS_PARLIAMENT);
    }

    @Test
    void auWaParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new AuWaParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Australia Western Australian Parliament Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(85);
        assertCommonInvariants(entities, ListSource.AU_WA_PARLIAMENT);
    }

    @Test
    void sgParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new SgParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Singapore Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(95);
        assertCommonInvariants(entities, ListSource.SG_PARLIAMENT);
    }

    @Test
    void sgTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new SgTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("SG TSFA First Schedule Terrorists: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(25);
        assertCommonInvariants(entities, ListSource.SG_TERRORISTS);
    }

    @Test
    void myParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new MyParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Malaysia Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(240);
        assertCommonInvariants(entities, ListSource.MY_PARLIAMENT);
    }

    @Test
    void npParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new NpParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Nepal House of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.NP_PARLIAMENT);
    }

    @Test
    void pkNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new PkNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Pakistan National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(280);
        assertCommonInvariants(entities, ListSource.PK_NATIONAL_ASSEMBLY);
    }

    @Test
    void bdParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new BdParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Bangladesh Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(290);
        assertCommonInvariants(entities, ListSource.BD_PARLIAMENT);
    }

    @Test
    void toLegislativeAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new ToLegislativeAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Tonga Legislative Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(22);
        assertCommonInvariants(entities, ListSource.TO_LEGISLATIVE_ASSEMBLY);
    }

    @Test
    void mhNitijela_shouldFetchAndParseEntities() throws Exception {
        var provider = new MhNitijelaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Marshall Islands Nitijela Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(28);
        assertCommonInvariants(entities, ListSource.MH_NITIJELA);
    }

    @Test
    void tnArp_shouldFetchAndParseEntities() throws Exception {
        var provider = new TnArpProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Tunisia Assembly of the Representatives of the People Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.TN_ARP);
    }

    @Test
    void bhNuwab_shouldFetchAndParseEntities() throws Exception {
        var provider = new BhNuwabProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Bahrain Council of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(35);
        assertCommonInvariants(entities, ListSource.BH_NUWAB);
    }

    @Test
    void tzBunge_shouldFetchAndParseEntities() throws Exception {
        var provider = new TzBungeProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Tanzania National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(350);
        assertCommonInvariants(entities, ListSource.TZ_BUNGE);
    }

    @Test
    void zwParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new ZwParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Zimbabwe Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.ZW_PARLIAMENT);
    }

    @Test
    void zmNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new ZmNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Zambia National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.ZM_NATIONAL_ASSEMBLY);
    }

    @Test
    void psTerrorists_shouldFetchAndParseEntities() throws Exception {
        var provider = new PsTerroristsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Palestine National Terrorist Designations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(40);
        assertCommonInvariants(entities, ListSource.PS_TERRORISTS);
    }

    @Test
    void saShura_shouldFetchAndParseEntities() throws Exception {
        var provider = new SaShuraProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Saudi Arabia Shura Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.SA_SHURA);
    }

    @Test
    void aeCabinet_shouldFetchAndParseEntities() throws Exception {
        var provider = new AeCabinetProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("United Arab Emirates Cabinet Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.AE_CABINET);
    }

    @Test
    void dzCouncilNation_shouldFetchAndParseEntities() throws Exception {
        var provider = new DzCouncilNationProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Algeria Council of the Nation Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.DZ_COUNCIL_NATION);
    }

    @Test
    void chFinmaRulings_shouldFetchAndParseEntities() throws Exception {
        var provider = new ChFinmaRulingsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("CH FINMA Final Rulings: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.CH_FINMA_RULINGS);
    }

    @Test
    void euEdes_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuEdesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("EU Early Detection and Exclusion System: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1);
        assertCommonInvariants(entities, ListSource.EU_EDES);
    }

    @Test
    void euCorMembers_shouldFetchAndParseEntities() throws Exception {
        var provider = new EuCorMembersProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("European Committee of the Regions Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.EU_COR_MEMBERS);
    }

    @Test
    void deBfvBannedOrgs_shouldFetchAndParseEntities() throws Exception {
        var provider = new DeBfvBannedOrganisationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Germany Banned Foreign Extremist Organisations: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(8);
        assertCommonInvariants(entities, ListSource.DE_BFV_BANNED_ORGS);
    }

    @Test
    void mcConseilNational_shouldFetchAndParseEntities() throws Exception {
        var provider = new McConseilNationalProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Monaco National Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.MC_CONSEIL_NATIONAL);
    }

    @Test
    void mdProcurementBan_shouldFetchAndParseEntities() throws Exception {
        var provider = new MdProcurementBanProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Moldova Public Procurement Ban List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.MD_PROCUREMENT_BAN);
    }

    @Test
    void kzKurultai_shouldFetchAndParseEntities() throws Exception {
        var provider = new KzKurultaiProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kazakhstan Kurultai Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(120);
        assertCommonInvariants(entities, ListSource.KZ_KURULTAI);
    }

    @Test
    void boSenado_shouldFetchAndParseEntities() throws Exception {
        var provider = new BoSenadoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Bolivia Chamber of Senators Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(30);
        assertCommonInvariants(entities, ListSource.BO_SENADO);
    }

    @Test
    void paAsamblea_shouldFetchAndParseEntities() throws Exception {
        var provider = new PaAsambleaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Panama National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(60);
        assertCommonInvariants(entities, ListSource.PA_ASAMBLEA);
    }

    @Test
    void uyParlamento_shouldFetchAndParseEntities() throws Exception {
        var provider = new UyParlamentoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Uruguay General Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(110);
        assertCommonInvariants(entities, ListSource.UY_PARLAMENTO);
    }

    @Test
    void usTnTerminatedProviders_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsTnTerminatedProvidersProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "US Tennessee TennCare Terminated Providers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.US_TN_TERMINATED_PROVIDERS);
    }

    @Test
    void usOriAdminActions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsOriAdminActionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US ORI PHS Administrative Actions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5);
        assertCommonInvariants(entities, ListSource.US_ORI_ADMIN_ACTIONS);
    }

    @Test
    void usFdicFailedBanks_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsFdicFailedBanksProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US FDIC Failed Banks: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.US_FDIC_FAILED_BANKS);
    }

    @Test
    void usStateSeniorOfficials_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsStateSeniorOfficialsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US State Department Senior Officials: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.US_STATE_SENIOR_OFFICIALS);
    }

    @Test
    void usDeaFugitives_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsDeaFugitivesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US DEA Fugitives: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(300);
        assertCommonInvariants(entities, ListSource.US_DEA_FUGITIVES);
    }

    @Test
    void usCoMedicaidTerminations_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsCoMedicaidTerminationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Colorado Medicaid Terminated Providers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(250);
        assertCommonInvariants(entities, ListSource.US_CO_MEDICAID_TERMINATIONS);
    }

    @Test
    void usKsMedicaidTerminations_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsKsMedicaidTerminationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Kansas Medicaid Terminated Providers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.US_KS_MEDICAID_TERMINATIONS);
    }

    @Test
    void usMaMassHealthExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsMaMassHealthExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "US Massachusetts MassHealth Suspensions and Exclusions: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.US_MA_MASSHEALTH_EXCLUSIONS);
    }

    @Test
    void usOhMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsOhMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "US Ohio Medicaid Excluded and Suspended Providers: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1500);
        assertCommonInvariants(entities, ListSource.US_OH_MEDICAID_EXCLUSIONS);
    }

    @Test
    void usSecLitigation_shouldFetchAndParseEntities() throws Exception {
        var provider = new SecLitigationReleasesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US SEC Litigation Releases: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(5000);
        assertCommonInvariants(entities, ListSource.US_SEC_LITIGATION);
    }

    @Test
    void plSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new PlSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Poland Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(72);
        assertCommonInvariants(entities, ListSource.PL_SENATE);
    }

    @Test
    void nlSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new NlSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Netherlands Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(52);
        assertCommonInvariants(entities, ListSource.NL_SENATE);
    }

    @Test
    void deBundesrat_shouldFetchAndParseEntities() throws Exception {
        var provider = new DeBundesratProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("German Bundesrat Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(126);
        assertCommonInvariants(entities, ListSource.DE_BUNDESRAT);
    }

    @Test
    void liLandtag_shouldFetchAndParseEntities() throws Exception {
        var provider = new LiLandtagProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Liechtenstein Landtag Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(24);
        assertCommonInvariants(entities, ListSource.LI_LANDTAG);
    }

    @Test
    void smConsiglio_shouldFetchAndParseEntities() throws Exception {
        var provider = new SmConsiglioProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "San Marino Great and General Council Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(42);
        assertCommonInvariants(entities, ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE);
    }

    @Test
    void adConsellGeneral_shouldFetchAndParseEntities() throws Exception {
        var provider = new AdConsellGeneralProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Andorra General Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(19);
        assertCommonInvariants(entities, ListSource.AD_CONSELL_GENERAL);
    }

    @Test
    void byCouncilOfTheRepublic_shouldFetchAndParseEntities() throws Exception {
        var provider = new ByCouncilOfTheRepublicProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Belarus Council of the Republic Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(40);
        assertCommonInvariants(entities, ListSource.BY_COUNCIL_OF_THE_REPUBLIC);
    }

    @Test
    void ruFederationCouncil_shouldFetchAndParseEntities() throws Exception {
        var provider = new RuFederationCouncilProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Russia Federation Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(124);
        assertCommonInvariants(entities, ListSource.RU_FEDERATION_COUNCIL);
    }

    @Test
    void azMilliMajlis_shouldFetchAndParseEntities() throws Exception {
        var provider = new AzMilliMajlisProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Azerbaijan Milli Majlis Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(87);
        assertCommonInvariants(entities, ListSource.AZ_MILLI_MAJLIS);
    }

    @Test
    void tmMejlis_shouldFetchAndParseEntities() throws Exception {
        var provider = new TmMejlisProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Turkmenistan Mejlis Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(87);
        assertCommonInvariants(entities, ListSource.TM_MEJLIS);
    }

    @Test
    void tjMajlisiMilli_shouldFetchAndParseEntities() throws Exception {
        var provider = new TjMajlisiMilliProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Tajikistan Majlisi Milli Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(22);
        assertCommonInvariants(entities, ListSource.TJ_MAJLISI_MILLI);
    }

    @Test
    void rwParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new RwParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Rwanda Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(38);
        assertCommonInvariants(entities, ListSource.RW_PARLIAMENT);
    }

    @Test
    void ghParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new GhParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Ghana Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(188);
        assertCommonInvariants(entities, ListSource.GH_PARLIAMENT);
    }

    @Test
    void lkParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new LkParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Sri Lanka Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(157);
        assertCommonInvariants(entities, ListSource.LK_PARLIAMENT);
    }

    @Test
    void ttParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new TtParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Trinidad and Tobago Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(67);
        assertCommonInvariants(entities, ListSource.TT_PARLIAMENT);
    }

    @Test
    void ciSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new CiSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Côte d'Ivoire Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(68);
        assertCommonInvariants(entities, ListSource.CI_SENATE);
    }

    @Test
    void tdSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new TdSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Chad Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(48);
        assertCommonInvariants(entities, ListSource.TD_SENATE);
    }

    @Test
    void tlParlamento_shouldFetchAndParseEntities() throws Exception {
        var provider = new TlParlamentoProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Timor-Leste National Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(45);
        assertCommonInvariants(entities, ListSource.TL_PARLAMENTO_NACIONAL);
    }

    @Test
    void sbParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new SbParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Solomon Islands National Parliament Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(34);
        assertCommonInvariants(entities, ListSource.SB_NATIONAL_PARLIAMENT);
    }

    @Test
    void qaShuraCouncil_shouldFetchAndParseEntities() throws Exception {
        var provider = new QaShuraCouncilProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Qatar Shura Council Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(34);
        assertCommonInvariants(entities, ListSource.QA_SHURA_COUNCIL);
    }

    @Test
    void moLegislativeAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new MoLegislativeAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Macao Legislative Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(23);
        assertCommonInvariants(entities, ListSource.MO_LEGISLATIVE_ASSEMBLY);
    }

    @Test
    void vuParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new VuParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Vanuatu Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(225);
        assertCommonInvariants(entities, ListSource.VU_PARLIAMENT);
    }

    @Test
    void cmNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new CmNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Cameroon National Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(120);
        assertCommonInvariants(entities, ListSource.CM_NATIONAL_ASSEMBLY);
    }

    @Test
    void ggDisqualifiedDirectors_shouldFetchAndParseEntities() throws Exception {
        var provider = new GgDisqualifiedDirectorsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Guernsey Disqualified Directors: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(4);
        assertCommonInvariants(entities, ListSource.GG_DISQUALIFIED_DIRECTORS);
    }

    @Test
    void hkIcacWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new HkIcacWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("ICAC Wanted Persons: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(42);
        assertCommonInvariants(entities, ListSource.HK_ICAC_WANTED);
    }

    @Test
    void ukNcaMostWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new UkNcaMostWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("NCA Most Wanted: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(13);
        assertCommonInvariants(entities, ListSource.UK_NCA_MOST_WANTED);
    }

    @Test
    void usSecretServiceWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsSecretServiceWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Secret Service Most Wanted: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(21);
        assertCommonInvariants(entities, ListSource.US_SECRET_SERVICE_WANTED);
    }

    @Test
    void usIceMostWanted_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsIceMostWantedProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US ICE Most Wanted: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(20);
        assertCommonInvariants(entities, ListSource.US_ICE_MOST_WANTED);
    }

    @Test
    void usFincenEnforcement_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsFincenEnforcementProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US FinCEN Enforcement Actions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(80);
        assertCommonInvariants(entities, ListSource.US_FINCEN_ENFORCEMENT);
    }

    @Test
    void luCssfSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new LuCssfSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Luxembourg CSSF Administrative Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(70);
        assertCommonInvariants(entities, ListSource.LU_CSSF_SANCTIONS);
    }

    @Test
    void usCftcEnforcement_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsCftcEnforcementProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US CFTC Enforcement Actions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(500);
        assertCommonInvariants(entities, ListSource.US_CFTC_ENFORCEMENT);
    }

    @Test
    void yeHouseOfRepresentatives_shouldFetchAndParseEntities() throws Exception {
        var provider = new YeHouseOfRepresentativesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Yemen House of Representatives Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(200);
        assertCommonInvariants(entities, ListSource.YE_HOUSE_OF_REPRESENTATIVES);
    }

    @Test
    void hkPrincipalOfficials_shouldFetchAndParseEntities() throws Exception {
        var provider = new HkPrincipalOfficialsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Hong Kong Principal Officials: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(17);
        assertCommonInvariants(entities, ListSource.HK_PRINCIPAL_OFFICIALS);
    }

    @Test
    void ukInvestmentBans_shouldFetchAndParseEntities() throws Exception {
        var provider = new UkInvestmentBansProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "UK Russia Financial and Investment Restrictions: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(8);
        assertCommonInvariants(entities, ListSource.UK_INVESTMENT_BANS);
    }

    @Test
    void liPostingViolations_shouldFetchAndParseEntities() throws Exception {
        var provider = new LiPostingViolationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Liechtenstein Entsendegesetz Violations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(25);
        assertCommonInvariants(entities, ListSource.LI_POSTING_VIOLATIONS);
    }

    @Test
    void beFlemishParliament_shouldFetchAndParseEntities() throws Exception {
        var provider = new BeFlemishParliamentProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Flemish Parliament Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(87);
        assertCommonInvariants(entities, ListSource.BE_FLEMISH_PARLIAMENT);
    }

    @Test
    void soSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new SoSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Somalia Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(38);
        assertCommonInvariants(entities, ListSource.SO_SENATE);
    }

    @Test
    void bfLegislativeAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new BfLegislativeAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Burkina Faso Legislative Assembly Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(50);
        assertCommonInvariants(entities, ListSource.BF_LEGISLATIVE_ASSEMBLY);
    }

    @Test
    void azDomesticList_shouldFetchAndParseEntities() throws Exception {
        var provider = new AzDomesticListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Azerbaijan Domestic Sanctions List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(25);
        assertCommonInvariants(entities, ListSource.AZ_DOMESTIC_SANCTIONS);
    }

    @Test
    void czNationalSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new CzNationalSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Czech National Sanctions List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.CZ_NATIONAL_SANCTIONS);
    }

    @Test
    void hkCedbSanctions_shouldFetchAndParseEntities() throws Exception {
        var provider = new HkCedbSanctionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Hong Kong Targeted Financial Sanctions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(550);
        assertCommonInvariants(entities, ListSource.HK_CEDB_SANCTIONS);
    }

    @Test
    void bisRequesterList_shouldFetchAndParseEntities() throws Exception {
        var provider = new BisRequesterListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US BIS Antiboycott Requester List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(150);
        assertCommonInvariants(entities, ListSource.US_BIS_REQUESTERS);
    }

    @Test
    void dkPepList_shouldFetchAndParseEntities() throws Exception {
        var provider = new DkPepListProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Denmark PEP List: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(800);
        assertCommonInvariants(entities, ListSource.DK_PEP_LIST);
    }

    @Test
    void ltSoeManagers_shouldFetchAndParseEntities() throws Exception {
        var provider = new LtSoeManagersProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Lithuania State-Owned Enterprise Managers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(140);
        assertCommonInvariants(entities, ListSource.LT_SOE_MANAGERS);
    }

    @Test
    void luMayorsAldermen_shouldFetchAndParseEntities() throws Exception {
        var provider = new LuMayorsAldermenProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Luxembourg Mayors and Aldermen: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(270);
        assertCommonInvariants(entities, ListSource.LU_MAYORS_ALDERMEN);
    }

    @Test
    void gaSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new GaSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Gabon Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(90);
        assertCommonInvariants(entities, ListSource.GA_SENATE);
    }

    @Test
    void gaNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new GaNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Gabon National Assembly Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(95);
        assertCommonInvariants(entities, ListSource.GA_NATIONAL_ASSEMBLY);
    }

    @Test
    void cmSenate_shouldFetchAndParseEntities() throws Exception {
        var provider = new CmSenateProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Cameroon Senate Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(70);
        assertCommonInvariants(entities, ListSource.CM_SENATE);
    }

    @Test
    void kyGrandCourtJudges_shouldFetchAndParseEntities() throws Exception {
        var provider = new KyGrandCourtJudgesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Cayman Islands Grand Court Judges: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(11);
        assertCommonInvariants(entities, ListSource.KY_GRAND_COURT_JUDGES);
    }

    @Test
    void keHighCourtJudges_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeHighCourtJudgesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kenya High Court Judges: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(80);
        assertCommonInvariants(entities, ListSource.KE_HIGH_COURT_JUDGES);
    }

    @Test
    void usScMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsScMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US South Carolina Medicaid Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(960);
        assertCommonInvariants(entities, ListSource.US_SC_MEDICAID_EXCLUSIONS);
    }

    @Test
    void usNdMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsNdMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US North Dakota Medicaid Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(133);
        assertCommonInvariants(entities, ListSource.US_ND_MEDICAID_EXCLUSIONS);
    }

    @Test
    void usInMedicaidTerminations_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsInMedicaidTerminationsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Indiana Medicaid Terminations: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(78);
        assertCommonInvariants(entities, ListSource.US_IN_MEDICAID_TERMINATIONS);
    }

    @Test
    void usWyMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsWyMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Wyoming Medicaid Exclusions: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(82);
        assertCommonInvariants(entities, ListSource.US_WY_MEDICAID_EXCLUSIONS);
    }

    @Test
    void ruStateDuma_shouldFetchAndParseEntities() throws Exception {
        var provider = new RuStateDumaProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Russia State Duma Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(315);
        assertCommonInvariants(entities, ListSource.RU_STATE_DUMA);
    }

    @Test
    void idDpd_shouldFetchAndParseEntities() throws Exception {
        var provider = new IdDpdProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Indonesia Regional Representative Council Members: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(350);
        assertCommonInvariants(entities, ListSource.ID_DPD);
    }

    @Test
    void snNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new SnNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Senegal National Assembly Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(116);
        assertCommonInvariants(entities, ListSource.SN_NATIONAL_ASSEMBLY);
    }

    @Test
    void fmCongress_shouldFetchAndParseEntities() throws Exception {
        var provider = new FmCongressProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Micronesia Congress Members: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(10);
        assertCommonInvariants(entities, ListSource.FM_CONGRESS);
    }

    @Test
    void ciNationalAssembly_shouldFetchAndParseEntities() throws Exception {
        var provider = new CiNationalAssemblyProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Côte d'Ivoire National Assembly Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(178);
        assertCommonInvariants(entities, ListSource.CI_NATIONAL_ASSEMBLY);
    }

    @Test
    void keCourtOfAppealJudges_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeCourtOfAppealJudgesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kenya Court of Appeal Judges: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(29);
        assertCommonInvariants(entities, ListSource.KE_COURT_OF_APPEAL_JUDGES);
    }

    @Test
    void keEnvironmentLandCourtJudges_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeEnvironmentLandCourtJudgesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Kenya Environment and Land Court Judges: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(43);
        assertCommonInvariants(entities, ListSource.KE_ENVIRONMENT_LAND_COURT_JUDGES);
    }

    @Test
    void keEmploymentLabourCourtJudges_shouldFetchAndParseEntities() throws Exception {
        var provider = new KeEmploymentLabourCourtJudgesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info(
                "Kenya Employment and Labour Relations Court Judges: fetched {} entities",
                entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(12);
        assertCommonInvariants(entities, ListSource.KE_EMPLOYMENT_LABOUR_COURT_JUDGES);
    }

    @Test
    void kyCourtOfAppealJudges_shouldFetchAndParseEntities() throws Exception {
        var provider = new KyCourtOfAppealJudgesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Cayman Islands Court of Appeal Judges: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(8);
        assertCommonInvariants(entities, ListSource.KY_COURT_OF_APPEAL_JUDGES);
    }

    @Test
    void kyMagistrates_shouldFetchAndParseEntities() throws Exception {
        var provider = new KyMagistratesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Cayman Islands Magistrates: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(3);
        assertCommonInvariants(entities, ListSource.KY_MAGISTRATES);
    }

    @Test
    void caHeadsOfMission_shouldFetchAndParseEntities() throws Exception {
        var provider = new CaHeadsOfMissionProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Canada Foreign Heads of Mission: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(190);
        assertCommonInvariants(entities, ListSource.CA_FOREIGN_HEADS_OF_MISSION);
    }

    @Test
    void cnNpcDeputies_shouldFetchAndParseEntities() throws Exception {
        var provider = new CnNpcDeputiesProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("China National People's Congress Deputies: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1960);
        assertCommonInvariants(entities, ListSource.CN_NPC_DEPUTIES);
    }

    @Test
    void ltIllegalGambling_shouldFetchAndParseEntities() throws Exception {
        var provider = new LtIllegalGamblingProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("Lithuania Illegal Gambling Operators: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(430);
        assertCommonInvariants(entities, ListSource.LT_ILLEGAL_GAMBLING);
    }

    @Test
    void usNeMedicaidExclusions_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsNeMedicaidExclusionsProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Nebraska Medicaid Excluded Providers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(990);
        assertCommonInvariants(entities, ListSource.US_NE_MEDICAID_EXCLUSIONS);
    }

    @Test
    void usDeSanctioneds_shouldFetchAndParseEntities() throws Exception {
        var provider = new UsDeSanctionedProvidersProvider();
        List<SanctionedEntity> entities = provider.fetch();

        log.info("US Delaware Sanctioned Providers: fetched {} entities", entities.size());
        assertThat(entities).hasSizeGreaterThanOrEqualTo(1250);
        assertCommonInvariants(entities, ListSource.US_DE_SANCTIONED_PROVIDERS);
    }
}
