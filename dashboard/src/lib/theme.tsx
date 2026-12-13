import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';

export type Theme = 'dark' | 'light';
const Ctx = createContext<{ theme: Theme; toggle: () => void }>({ theme: 'dark', toggle: () => {} });

// The theme's colours are CSS variables keyed on <html data-theme>. Maps and charts read them with getComputedStyle
// while rendering (useMemo keyed on the theme), so the attribute must change before React re-renders, not in an
// effect afterwards: otherwise they read the previous theme's colours and stay one toggle behind.
const apply = (t: Theme) => document.documentElement.setAttribute('data-theme', t);

export function ThemeProvider({ children }: { children: ReactNode }) {
  const [theme, setTheme] = useState<Theme>(() => {
    const t = (localStorage.getItem('sieve-theme') as Theme) || 'dark';
    apply(t);
    return t;
  });
  useEffect(() => { localStorage.setItem('sieve-theme', theme); }, [theme]);
  const toggle = useCallback(() => {
    const next: Theme = document.documentElement.getAttribute('data-theme') === 'light' ? 'dark' : 'light';
    apply(next);
    setTheme(next);
  }, []);
  return <Ctx.Provider value={{ theme, toggle }}>{children}</Ctx.Provider>;
}
export const useTheme = () => useContext(Ctx);
