package dev.sieve.ingest;

import dev.sieve.core.model.ListSource;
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
import dev.sieve.ingest.il.IlCryptoSeizureProvider;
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
import dev.sieve.ingest.ua.UaNsdcProvider;
import dev.sieve.ingest.ua.UaSfmsProvider;
import dev.sieve.ingest.uarada.UaVerkhovnaRadaProvider;
import dev.sieve.ingest.uk.UkHmtProvider;
import dev.sieve.ingest.uk.UkProscribedProvider;
import dev.sieve.ingest.ukdq.UkDisqualifiedDirectorsProvider;
import dev.sieve.ingest.ukinvban.UkInvestmentBansProvider;
import dev.sieve.ingest.uknca.UkNcaMostWantedProvider;
import dev.sieve.ingest.ukparl.UkParliamentProvider;
import dev.sieve.ingest.ukpsc.UkPscLinkedProvider;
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
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Creates one provider per {@link dev.sieve.core.model.ListSource} with default settings. */
public final class ProviderRegistry {

    private ProviderRegistry() {}

    /**
     * Creates every provider with its default URL and HTTP client.
     *
     * <p>The UA NSDC provider reads its API key from {@code SIEVE_NSDC_API_KEY} and fails at fetch
     * time when the key is missing.
     *
     * @return one provider per list source, in {@link dev.sieve.core.model.ListSource} order
     */
    public static List<ListProvider> defaults() {
        return List.of(
                new OfacSdnProvider(),
                new OfacNonSdnProvider(),
                new UsTradeCslProvider(),
                new BisEntityListProvider(),
                new BisMilitaryEndUserProvider(),
                new EuConsolidatedProvider(),
                new EuSanctionsMapProvider(),
                new EuTravelBansProvider(),
                new EuJournalProvider(),
                new UnConsolidatedProvider(),
                new UkHmtProvider(),
                new CanadaConsolidatedProvider(),
                new ChSecoProvider(),
                new AuDfatProvider(),
                new FrTresorProvider(),
                new BeFodProvider(),
                new NzRussiaProvider(),
                new JpMofProvider(),
                new TrMasakProvider(),
                new PlMswiaProvider(),
                new IlWmdTerrorProvider(),
                new MdTerrorProvider(),
                new McFundFreezingProvider(),
                new UaNsdcProvider(),
                new QaNctcProvider(),
                new ZaFicProvider(),
                new LvFiuProvider(),
                new ArRepetProvider(),
                new InMhaProvider(),
                new InMhaOrgProvider(),
                new FbiWantedProvider(),
                new EuMostWantedProvider(),
                new WorldBankDebarredProvider(),
                new WikidataPepProvider(),
                new GleifStateOwnedProvider(),
                new GleifSanctionLinkedProvider(),
                new HhsOigLeieProvider(),
                new TwShtcProvider(),
                new CaListedTerroristsProvider(),
                new NlTerrorismProvider(),
                new SaPcctProvider(),
                new IqAmlProvider(),
                new LtEntryBanProvider(),
                new BrSlaveLabourProvider(),
                new IlCryptoSeizureProvider(),
                new UkPscLinkedProvider(),
                new PlGiifProvider(),
                new UkProscribedProvider(),
                new AuListedTerroristsProvider(),
                new NzDesignatedTerroristsProvider(),
                new BrCeisProvider(),
                new UkDisqualifiedDirectorsProvider(),
                new CzTerroristsProvider(),
                new SamExclusionsProvider(),
                new UsStateFtoProvider(),
                new UsStateTelProvider(),
                new JpMetiEndUserListProvider(),
                new BrCnepProvider(),
                BrTcuProvider.inidoneos(),
                BrTcuProvider.inabilitados(),
                new EsmaSanctionsProvider(),
                new EsmaSuspensionsProvider(),
                new UaGurProvider(),
                new IdbSanctionsProvider(),
                new KeFrcProvider(),
                new NgNigsacProvider(),
                new IdDttotProvider(),
                new TnCnlctProvider(),
                new ThAmloProvider(),
                new AuSanctionedSponsorsProvider(),
                new InNseDebarredProvider(),
                new ChFinmaWarningListProvider(),
                new TrSpkTradingBansProvider(),
                new PlPoliceWantedProvider(),
                new UkParliamentProvider(),
                new CiaWorldLeadersProvider(),
                new UsStateLegislatorsProvider(),
                new FrElectedOfficialsProvider(),
                new BrPepProvider(),
                new UsCongressProvider(),
                new EuParliamentProvider(),
                new UsUflpaEntityListProvider(),
                new DeBundestagProvider(),
                new CaHouseOfCommonsProvider(),
                new UaVerkhovnaRadaProvider(),
                new PlSejmProvider(),
                new NoStortingProvider(),
                new LtSeimasProvider(),
                new ChParliamentProvider(),
                new NlTweedeKamerProvider(),
                new BrCamaraProvider(),
                new DkFolketingProvider(),
                new SeRiksdagProvider(),
                new IeOireachtasProvider(),
                new ClCamaraProvider(),
                new CzChamberOfDeputiesProvider(),
                new BrSenadoProvider(),
                new IsAlthingiProvider(),
                new TwLegislativeYuanProvider(),
                new BeChamberProvider(),
                new ArSenadoProvider(),
                new JpShugiinProvider(),
                new JpSangiinProvider(),
                new HrSaborProvider(),
                new BgNationalAssemblyProvider(),
                new EeRiigikoguProvider(),
                new LuChamberProvider(),
                new RoSenatProvider(),
                new NiAssemblyProvider(),
                new RsNationalAssemblyProvider(),
                new KeNationalAssemblyProvider(),
                new ScottishParliamentProvider(),
                new KeSenateProvider(),
                new BaParliamentaryAssemblyProvider(),
                new ItSenatoProvider(),
                new CoSenadoProvider(),
                new BoDiputadosProvider(),
                new UsOccEnforcementProvider(),
                new UsFedEnforcementProvider(),
                new InterpolRedNoticesProvider(),
                new UsPaMedicheckProvider(),
                new UsArMedicaidExclusionsProvider(),
                new InLokSabhaProvider(),
                new UsNyOmigExclusionsProvider(),
                new UsKyMedicaidTerminationsProvider(),
                new UsMdSanctionedProvidersProvider(),
                new AdbSanctionsProvider(),
                new AfdbDebarredProvider(),
                BrBcbProvider.disqualified(),
                BrBcbProvider.prohibited(),
                new UaSfmsProvider(),
                new EgTerroristsProvider(),
                new BkaWantedProvider(),
                new NlMostWantedProvider(),
                new UsStateCubaProvider(),
                new UsStateKleptoProvider(),
                new SecPauseProvider(),
                new SecHarmedInvestorsProvider(),
                new MyBnmAlertProvider(),
                new SiBusinessRestrictionsProvider(),
                new UsMtMedicaidExclusionsProvider(),
                new UsVtMedicaidExclusionsProvider(),
                new UsWaMedicaidTerminationsProvider(),
                new UsMoMedicaidSanctionsProvider(),
                new UsMiMedicaidSanctionsProvider(),
                new UsPlumBookProvider(),
                new EsCongresoProvider(),
                new EsSenadoProvider(),
                new RoCdepProvider(),
                new LvSaeimaProvider(),
                new GrParliamentProvider(),
                new FiEduskuntaProvider(),
                new MtParliamentProvider(),
                new CyParliamentProvider(),
                new SiNationalAssemblyProvider(),
                new ZaParliamentProvider(),
                new ArDiputadosProvider(),
                new NzParliamentProvider(),
                new AuParliamentProvider(),
                new PhSenateProvider(),
                new EbrdIneligibleProvider(),
                new MyScInvestorAlertProvider(),
                new MyScAobSanctionsProvider(),
                new EeInternationalSanctionsProvider(),
                new UsCbpWroProvider(),
                new ParisMouBannedProvider(),
                new TokyoMouDetentionProvider(),
                new BlackSeaMouDetentionProvider(),
                new AtNationalratProvider(),
                new TrTbmmProvider(),
                new CoCamaraProvider(),
                new CaSenateProvider(),
                new PhGppbBlacklistProvider(),
                new UsDcExcludedPartiesProvider(),
                new UsFdaDisqualifiedInvestigatorsProvider(),
                new BisAntiboycottProvider(),
                new NoNbimExclusionsProvider(),
                new UsFincenSpecialMeasuresProvider(),
                new PyCongresoProvider(),
                new HnCongresoProvider(),
                new MnStateGreatKhuralProvider(),
                new KgJogorkuKeneshProvider(),
                new UzSenateProvider(),
                new AlKuvendiProvider(),
                new MeSkupstinaProvider(),
                new UzLegislativeChamberProvider(),
                new BtNationalCouncilProvider(),
                new MgNationalAssemblyProvider(),
                new CdNationalAssemblyProvider(),
                new MaHouseOfRepresentativesProvider(),
                new AuVicParliamentProvider(),
                new PeCongresoProvider(),
                new PkSenateProvider(),
                new NiAsambleaNacionalProvider(),
                new BjNationalAssemblyProvider(),
                new SrNationalAssemblyProvider(),
                new KiManeabaProvider(),
                new TnCnrdProvider(),
                new HkLegcoProvider(),
                new AuNswParliamentProvider(),
                new AuSaParliamentProvider(),
                new AuActAssemblyProvider(),
                new AuNtAssemblyProvider(),
                new AuTasParliamentProvider(),
                new AuWaParliamentProvider(),
                new SgParliamentProvider(),
                new SgTerroristsProvider(),
                new MyParliamentProvider(),
                new NpParliamentProvider(),
                new PkNationalAssemblyProvider(),
                new BdParliamentProvider(),
                new ToLegislativeAssemblyProvider(),
                new MhNitijelaProvider(),
                new TnArpProvider(),
                new BhNuwabProvider(),
                new TzBungeProvider(),
                new ZwParliamentProvider(),
                new ZmNationalAssemblyProvider(),
                new PsTerroristsProvider(),
                new SaShuraProvider(),
                new AeCabinetProvider(),
                new DzCouncilNationProvider(),
                new ChFinmaRulingsProvider(),
                new EuEdesProvider(),
                new EuCorMembersProvider(),
                new DeBfvBannedOrganisationsProvider(),
                new McConseilNationalProvider(),
                new MdProcurementBanProvider(),
                new KzKurultaiProvider(),
                new BoSenadoProvider(),
                new PaAsambleaProvider(),
                new UyParlamentoProvider(),
                new UsTnTerminatedProvidersProvider(),
                new UsOriAdminActionsProvider(),
                new UsFdicFailedBanksProvider(),
                new UsStateSeniorOfficialsProvider(),
                new UsDeaFugitivesProvider(),
                new UsCoMedicaidTerminationsProvider(),
                new UsKsMedicaidTerminationsProvider(),
                new UsMaMassHealthExclusionsProvider(),
                new UsOhMedicaidExclusionsProvider(),
                new SecLitigationReleasesProvider(),
                new PlSenateProvider(),
                new NlSenateProvider(),
                new DeBundesratProvider(),
                new LiLandtagProvider(),
                new SmConsiglioProvider(),
                new AdConsellGeneralProvider(),
                new ByCouncilOfTheRepublicProvider(),
                new RuFederationCouncilProvider(),
                new AzMilliMajlisProvider(),
                new TmMejlisProvider(),
                new TjMajlisiMilliProvider(),
                new RwParliamentProvider(),
                new GhParliamentProvider(),
                new LkParliamentProvider(),
                new TtParliamentProvider(),
                new CiSenateProvider(),
                new TdSenateProvider(),
                new TlParlamentoProvider(),
                new SbParliamentProvider(),
                new QaShuraCouncilProvider(),
                new MoLegislativeAssemblyProvider(),
                new VuParliamentProvider(),
                new CmNationalAssemblyProvider(),
                new GgDisqualifiedDirectorsProvider(),
                new HkIcacWantedProvider(),
                new UkNcaMostWantedProvider(),
                new UsSecretServiceWantedProvider(),
                new UsIceMostWantedProvider(),
                new UsFincenEnforcementProvider(),
                new LuCssfSanctionsProvider(),
                new UsCftcEnforcementProvider(),
                new YeHouseOfRepresentativesProvider(),
                new HkPrincipalOfficialsProvider(),
                new UkInvestmentBansProvider(),
                new LiPostingViolationsProvider(),
                new BeFlemishParliamentProvider(),
                new SoSenateProvider(),
                new BfLegislativeAssemblyProvider(),
                new AzDomesticListProvider(),
                new CzNationalSanctionsProvider(),
                new HkCedbSanctionsProvider(),
                new BisRequesterListProvider(),
                new DkPepListProvider(),
                new LtSoeManagersProvider(),
                new LuMayorsAldermenProvider(),
                new GaSenateProvider(),
                new GaNationalAssemblyProvider(),
                new CmSenateProvider(),
                new KyGrandCourtJudgesProvider(),
                new KeHighCourtJudgesProvider(),
                new UsScMedicaidExclusionsProvider(),
                new UsNdMedicaidExclusionsProvider(),
                new UsInMedicaidTerminationsProvider(),
                new UsWyMedicaidExclusionsProvider(),
                new RuStateDumaProvider(),
                new IdDpdProvider(),
                new SnNationalAssemblyProvider(),
                new FmCongressProvider(),
                new CiNationalAssemblyProvider(),
                new KeCourtOfAppealJudgesProvider(),
                new KeEnvironmentLandCourtJudgesProvider(),
                new KeEmploymentLabourCourtJudgesProvider(),
                new KyCourtOfAppealJudgesProvider(),
                new KyMagistratesProvider(),
                new CaHeadsOfMissionProvider(),
                new CnNpcDeputiesProvider(),
                new LtIllegalGamblingProvider(),
                new UsNeMedicaidExclusionsProvider(),
                new UsDeSanctionedProvidersProvider());
    }

    /** Environment variable holding the UA NSDC API key. */
    public static final String NSDC_API_KEY_ENV = "SIEVE_NSDC_API_KEY";

    /**
     * Picks the providers a server runs, the same way for every server.
     *
     * <p>A list named in {@code enabled} follows that flag; every other list follows {@code
     * enableOthers}. The UA NSDC list is left out unless its API key is set, because without the
     * key every fetch fails. A URL in {@code urls} replaces the list's default download address
     * where the provider accepts one; for other lists it is ignored and {@link
     * #acceptsUrl(ListSource)} is false.
     *
     * @param enabled per-list on/off switches
     * @param urls per-list download addresses
     * @param enableOthers whether lists absent from {@code enabled} are loaded
     * @return the providers to run, in {@link ListSource} order
     */
    public static List<ListProvider> select(
            Map<ListSource, Boolean> enabled, Map<ListSource, URI> urls, boolean enableOthers) {
        Objects.requireNonNull(enabled, "enabled must not be null");
        Objects.requireNonNull(urls, "urls must not be null");
        boolean nsdcKey = hasText(System.getenv(NSDC_API_KEY_ENV));
        List<ListProvider> selected = new ArrayList<>();
        for (ListProvider provider : defaults()) {
            ListSource source = provider.source();
            if (!enabled.getOrDefault(source, enableOthers)) {
                continue;
            }
            if (source == ListSource.UA_NSDC && !nsdcKey) {
                continue;
            }
            URI url = urls.get(source);
            selected.add(url == null ? provider : withUrl(source, url).orElse(provider));
        }
        return List.copyOf(selected);
    }

    /**
     * Whether a list's download address can be configured.
     *
     * @param source the list
     * @return true when {@link #withUrl(ListSource, URI)} creates a provider for it
     */
    public static boolean acceptsUrl(ListSource source) {
        return withUrl(source, URI.create("https://localhost/")).isPresent();
    }

    /**
     * Creates a list's provider reading from another address, for mirrors and tests.
     *
     * @param source the list
     * @param url the address to download from
     * @return the provider, or empty when this list's provider takes no address
     */
    public static Optional<ListProvider> withUrl(ListSource source, URI url) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(url, "url must not be null");
        return switch (source) {
            case OFAC_SDN -> Optional.of(new OfacSdnProvider(url));
            case OFAC_NONSDN -> Optional.of(new OfacNonSdnProvider(url));
            case US_TRADE_CSL -> Optional.of(new UsTradeCslProvider(url));
            case US_BIS_ENTITY -> Optional.of(new BisEntityListProvider(url));
            case US_BIS_MEU -> Optional.of(new BisMilitaryEndUserProvider(url));
            case EU_CONSOLIDATED -> Optional.of(new EuConsolidatedProvider(url));
            case EU_SANCTIONS_MAP -> Optional.of(new EuSanctionsMapProvider(url));
            case EU_TRAVEL_BANS -> Optional.of(new EuTravelBansProvider(url));
            case EU_JOURNAL -> Optional.of(new EuJournalProvider(url));
            case UN_CONSOLIDATED -> Optional.of(new UnConsolidatedProvider(url));
            case UK_HMT -> Optional.of(new UkHmtProvider(url));
            case CA_CONSOLIDATED -> Optional.of(new CanadaConsolidatedProvider(url));
            case CH_SECO -> Optional.of(new ChSecoProvider(url));
            case AU_DFAT -> Optional.of(new AuDfatProvider(url));
            case FR_TRESOR -> Optional.of(new FrTresorProvider(url));
            case BE_FOD -> Optional.of(new BeFodProvider(url));
            case NZ_RUSSIA -> Optional.of(new NzRussiaProvider(url));
            case JP_MOF -> Optional.of(new JpMofProvider(url));
            case PL_MSWIA -> Optional.of(new PlMswiaProvider(url));
            case MD_TERROR -> Optional.of(new MdTerrorProvider(url));
            case MC_FUND_FREEZING -> Optional.of(new McFundFreezingProvider(url));
            case UA_NSDC -> Optional.of(new UaNsdcProvider(url));
            case QA_NCTC -> Optional.of(new QaNctcProvider(url));
            case ZA_FIC -> Optional.of(new ZaFicProvider(url));
            case LV_FIU -> Optional.of(new LvFiuProvider(url));
            case US_HHS_LEIE -> Optional.of(new HhsOigLeieProvider(url));
            case TW_SHTC -> Optional.of(new TwShtcProvider(url));
            default -> Optional.empty();
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
