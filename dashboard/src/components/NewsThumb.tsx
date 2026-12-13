import { useEffect, useState } from 'react';
import { Icon } from '../lib/icons';

/**
 * The picture of a news article: the preview image the article shares (GDELT records it), else the
 * site's own icon on a plain tile, else a newspaper glyph. The picture loads from the news site,
 * without a referrer, only when the card scrolls into view.
 */
export function NewsThumb({ image, domain, size = 'md' }: { image?: string; domain?: string; size?: 'sm' | 'md' | 'lg' }) {
  const site = domain && /^[a-z0-9.-]+$/i.test(domain) ? domain.replace(/^www\./, '') : undefined;
  // 0: article picture, 1: site icon, 2: glyph
  const first = image?.startsWith('https://') ? 0 : site ? 1 : 2;
  const [step, setStep] = useState(first);
  useEffect(() => setStep(first), [first, image, site]);
  const next = () => setStep(s => (s === 0 && site ? 1 : 2));
  return (
    <span className={'news-thumb ' + size + (step === 0 ? ' pic' : '')} aria-hidden="true">
      {step === 0 && <img src={image} alt="" loading="lazy" decoding="async" referrerPolicy="no-referrer" onError={next} onLoad={e => { if (e.currentTarget.naturalWidth < 40) next(); }} />}
      {step === 1 && <><img className="fav" src={`https://${site}/favicon.ico`} alt="" loading="lazy" referrerPolicy="no-referrer" onError={next} /><span className="site">{site}</span></>}
      {step === 2 && <Icon name="newspaper" size={size === 'sm' ? 18 : 24} />}
    </span>
  );
}
