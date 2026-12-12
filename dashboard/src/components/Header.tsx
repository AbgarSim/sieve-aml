import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import { Icon } from '../lib/icons';
import { useTheme } from '../lib/theme';
import { SIEVE } from '../data/snapshot';

/** The five sections of the site, by the job an analyst comes to do. */
const LINKS: [string, string][] = [['Screen', '/search'], ['Watch', '/'], ['Enforcement', '/monitoring'], ['Data', '/data'], ['About', '/about']];

/** The pages inside each section, shown as tabs under the header. */
const TABS: Record<string, [string, string][]> = {
  Screen: [['Name or wallet', '/search'], ['Onboard a customer', '/onboard'], ['Payment message', '/payment'], ['Daily rescreen', '/rescreen']],
  Watch: [['Map', '/'], ['Changes by night', '/changes'], ['Year in review', '/review']],
  Enforcement: [['Actions and news', '/monitoring'], ['Report a breach', '/report']],
  Data: [['Overview', '/data'], ['Sources', '/sources'], ['History', '/history'], ['Test data', '/testdata'], ['Downloads', '/downloads']],
};

/** A link to a section of the overview page. The app uses hash routing, so sections are a query parameter. */
export function SectionLink({ id, className, children, onClick, ...rest }: { id: string; className?: string; children: ReactNode; onClick?: () => void; 'aria-current'?: 'page' }) {
  return <Link to={`/data?section=${id}`} className={className} onClick={() => { onClick?.(); document.getElementById(id)?.scrollIntoView({ behavior: 'smooth' }); }} {...rest}>{children}</Link>;
}

/**
 * The site header. `active` names the section; `tab` marks a section tab as current for a page beneath it (a source page under Sources);
 * `subnav` adds in-page anchors after the section tabs.
 */
export function Header({ active, tab, hideSearch, subnav, activeSection }: { active?: string; tab?: string; hideSearch?: boolean; subnav?: [string, string][]; activeSection?: string }) {
  const { theme, toggle } = useTheme();
  const nav = useNavigate();
  const [menu, setMenu] = useState(false);
  const q = useRef<HTMLInputElement>(null);
  useEffect(() => {
    const k = (e: KeyboardEvent) => { if (e.key === '/' && !/input|textarea|select/i.test((document.activeElement as HTMLElement)?.tagName)) { e.preventDefault(); (document.getElementById('big-q') ?? q.current)?.focus(); } };
    document.addEventListener('keydown', k); return () => document.removeEventListener('keydown', k);
  }, []);
  const submit = (e: FormEvent) => { e.preventDefault(); nav('/search?q=' + encodeURIComponent(q.current?.value ?? '')); };
  return (
    <>
      <header className={'hdr' + (menu ? ' menu' : '')}>
        <div className="wrap hdr-in">
          <Link className="logo" to="/"><img src="sieve-aml-icon.svg" alt="" /><span className="logo-t">SIEVE<span className="byline">by Abgar Simonean</span></span></Link>
          <nav className="nav" aria-label="Primary" onClick={() => setMenu(false)}>
            {LINKS.map(([l, to]) => <Link key={l} to={to} aria-current={l === active ? 'page' : undefined}>{l}</Link>)}
          </nav>
          <div className="hdr-right">
            {SIEVE.snapshot.sample && <span className="pill warn" title="Fictional sample data for local development"><span className="d" />Sample data</span>}
            {!hideSearch && (
              <form className="search" role="search" onSubmit={submit}>
                <Icon name="search" /><input ref={q} name="q" placeholder="Screen a name or wallet…" autoComplete="off" aria-label="Search entities" /><span className="kbd">/</span>
              </form>
            )}
            <button className="ibtn" aria-label="Toggle theme" onClick={toggle}><Icon name={theme === 'dark' ? 'sun' : 'moon'} size={18} /></button>
            <a className="ibtn" href="https://github.com/AbgarSim/sieve-aml" target="_blank" rel="noopener" aria-label="GitHub repository"><Icon name="code" size={18} /></a>
            <button className="ibtn menu-btn" aria-label="Menu" onClick={() => setMenu(m => !m)}><Icon name="menu" size={18} /></button>
          </div>
        </div>
      </header>
      {active && TABS[active] && (
        <div className="subnav"><nav className="wrap subnav-in" aria-label={active}>
          {TABS[active].map(([l, to]) => <NavLink key={to} to={to} end className={({ isActive }) => (isActive || to === tab ? 'on' : '')}>{l}</NavLink>)}
          {subnav && <span className="subnav-sep" aria-hidden="true" />}
          {subnav?.map(([l, id]) => <SectionLink key={id} id={id} className={'sec' + (activeSection === id ? ' on' : '')}>{l}</SectionLink>)}
        </nav></div>
      )}
    </>
  );
}
