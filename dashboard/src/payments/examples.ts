// Example messages for the payment check. Names are made up, except the banks and companies that the
// "listed parties" example names because public sanctions lists name them.

export interface Example { id: string; label: string; hint: string; text: string }

const CLEAN = `<?xml version="1.0" encoding="UTF-8"?>
<Document xmlns="urn:iso:std:iso:20022:tech:xsd:pacs.008.001.08">
  <FIToFICstmrCdtTrf>
    <GrpHdr>
      <MsgId>EX-CLEAN-0001</MsgId>
      <CreDtTm>2026-12-12T09:30:00Z</CreDtTm>
      <NbOfTxs>1</NbOfTxs>
      <SttlmInf><SttlmMtd>CLRG</SttlmMtd></SttlmInf>
    </GrpHdr>
    <CdtTrfTxInf>
      <PmtId><EndToEndId>INV-2026-0412</EndToEndId><UETR>0f4a6d2e-7b1c-4f7e-9a3d-2c8e5b1f6a90</UETR></PmtId>
      <IntrBkSttlmAmt Ccy="EUR">18450.00</IntrBkSttlmAmt>
      <IntrBkSttlmDt>2026-12-14</IntrBkSttlmDt>
      <ChrgBr>SLEV</ChrgBr>
      <Dbtr>
        <Nm>Hollmann Werkzeugbau GmbH</Nm>
        <PstlAdr><StrtNm>Industriestrasse</StrtNm><BldgNb>12</BldgNb><PstCd>70565</PstCd><TwnNm>Stuttgart</TwnNm><Ctry>DE</Ctry></PstlAdr>
        <Id><OrgId><LEI>5299000EXAMPLE000001</LEI></OrgId></Id>
      </Dbtr>
      <DbtrAcct><Id><IBAN>DE89370400440532013000</IBAN></Id></DbtrAcct>
      <DbtrAgt><FinInstnId><BICFI>COBADEFFXXX</BICFI></FinInstnId></DbtrAgt>
      <CdtrAgt><FinInstnId><BICFI>BNPAFRPPXXX</BICFI></FinInstnId></CdtrAgt>
      <Cdtr>
        <Nm>Atelier Moreau et Fils SARL</Nm>
        <PstlAdr><StrtNm>Rue des Forges</StrtNm><BldgNb>4</BldgNb><PstCd>69007</PstCd><TwnNm>Lyon</TwnNm><Ctry>FR</Ctry></PstlAdr>
      </Cdtr>
      <CdtrAcct><Id><IBAN>FR7630006000011234567890189</IBAN></Id></CdtrAcct>
      <RmtInf><Ustrd>Invoice 2026-0412 tooling parts</Ustrd></RmtInf>
    </CdtTrfTxInf>
  </FIToFICstmrCdtTrf>
</Document>`;

const LISTED = `<?xml version="1.0" encoding="UTF-8"?>
<Document xmlns="urn:iso:std:iso:20022:tech:xsd:pacs.008.001.08">
  <FIToFICstmrCdtTrf>
    <GrpHdr>
      <MsgId>EX-LISTED-0002</MsgId>
      <CreDtTm>2026-12-12T11:05:00Z</CreDtTm>
      <NbOfTxs>1</NbOfTxs>
      <SttlmInf><SttlmMtd>INDA</SttlmMtd></SttlmInf>
    </GrpHdr>
    <CdtTrfTxInf>
      <PmtId><EndToEndId>FRT-88213</EndToEndId></PmtId>
      <IntrBkSttlmAmt Ccy="USD">642000.00</IntrBkSttlmAmt>
      <IntrBkSttlmDt>2026-12-15</IntrBkSttlmDt>
      <ChrgBr>SHAR</ChrgBr>
      <Dbtr>
        <Nm>Northbay Commodities FZE</Nm>
        <PstlAdr><TwnNm>Dubai</TwnNm><Ctry>AE</Ctry></PstlAdr>
      </Dbtr>
      <DbtrAgt><FinInstnId><BICFI>EXAMAEADXXX</BICFI><Nm>Example Gulf Bank</Nm></FinInstnId></DbtrAgt>
      <IntrmyAgt1><FinInstnId><BICFI>MELIIRTH</BICFI><Nm>Bank Melli Iran</Nm></FinInstnId></IntrmyAgt1>
      <CdtrAgt><FinInstnId><Nm>Sovcombank</Nm><PstlAdr><TwnNm>Moscow</TwnNm><Ctry>RU</Ctry></PstlAdr></FinInstnId></CdtrAgt>
      <Cdtr>
        <Nm>Sovcomflot</Nm>
        <PstlAdr><TwnNm>Saint Petersburg</TwnNm><Ctry>RU</Ctry></PstlAdr>
      </Cdtr>
      <RmtInf><Ustrd>Freight and demurrage, crude cargo</Ustrd></RmtInf>
    </CdtTrfTxInf>
  </FIToFICstmrCdtTrf>
</Document>`;

const NEAR = `{1:F01EXAMGB2LAXXX0000000000}{2:I103EXAMCHZZXXXXN}{3:{121:5d1c9a7e-2f43-4b8e-a1d6-0e9f3c7b2a11}}{4:
:20:REF-2026-77311
:23B:CRED
:32A:261214GBP25000,00
:50F:/GB29NWBK60161331926819
1/Peter Ivanov
2/14 Example Road
3/GB/London
4/19710302
5/RU/Moscow
:52A:EXAMGB2L
:57A:EXAMCHZZ
:59:/CH9300762011623852957
Ivan Petrov
Bahnhofstrasse 1
8001 Zurich
:70:Family support
:71A:SHA
-}`;

export const EXAMPLES: Example[] = [
  { id: 'clean', label: 'Clean', hint: 'A euro invoice payment between two companies (pacs.008)', text: CLEAN },
  { id: 'listed', label: 'Listed parties', hint: 'A dollar payment routed through banks and a payee that sanctions lists name (pacs.008)', text: LISTED },
  { id: 'near', label: 'Common names', hint: 'A sterling MT103 between two people with common names: hits to review, told apart by date of birth', text: NEAR },
];
