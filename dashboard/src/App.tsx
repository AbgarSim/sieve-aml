import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import Dashboard from './pages/Dashboard/Dashboard';
import Search from './pages/Search';
import Entity from './pages/Entity';
import Source from './pages/Source';
import About from './pages/About';
import Sources from './pages/Sources';
import Changes from './pages/Changes';
import Downloads from './pages/Downloads';
import Monitoring from './pages/Monitoring';
import Watch from './pages/Watch';
import Report from './pages/Report';
import Onboarding from './pages/Onboarding';
import ComponentSheet from './pages/ComponentSheet';

/** The site opens on the overview; /overview links from when About was the opening page land there too. */
function OldOverview() {
  const { search } = useLocation();
  return <Navigate to={'/' + search} replace />;
}

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<Dashboard />} />
      <Route path="/overview" element={<OldOverview />} />
      <Route path="/about" element={<About />} />
      <Route path="/search" element={<Search />} />
      <Route path="/entity/:source/:id" element={<Entity />} />
      <Route path="/sources" element={<Sources />} />
      <Route path="/source/:id" element={<Source />} />
      <Route path="/changes" element={<Changes />} />
      <Route path="/downloads" element={<Downloads />} />
      <Route path="/watch" element={<Watch />} />
      <Route path="/monitoring" element={<Monitoring />} />
      <Route path="/report" element={<Report />} />
      <Route path="/onboard" element={<Onboarding />} />
      <Route path="/components" element={<ComponentSheet />} />
    </Routes>
  );
}
