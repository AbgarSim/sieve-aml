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
import Review from './pages/Review';
import Payment from './pages/Payment';
import Rescreen from './pages/Rescreen';
import Dossier from './pages/Dossier';
import History from './pages/History';
import TestData from './pages/TestData';

/** Sends an old address to where its page lives now, keeping the query. */
function Moved({ to }: { to: string }) {
  const { search } = useLocation();
  return <Navigate to={to + search} replace />;
}

/** The site opens on Watch; links from when the overview was the opening page (`/?section=map`) land on the Data overview. */
function Home() {
  const { search } = useLocation();
  return new URLSearchParams(search).has('section') ? <Navigate to={'/data' + search} replace /> : <Watch />;
}

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<Home />} />
      <Route path="/watch" element={<Moved to="/" />} />
      <Route path="/data" element={<Dashboard />} />
      <Route path="/overview" element={<Moved to="/data" />} />
      <Route path="/about" element={<About />} />
      <Route path="/search" element={<Search />} />
      <Route path="/entity/:source/:id" element={<Entity />} />
      <Route path="/entity/:source/:id/dossier" element={<Dossier />} />
      <Route path="/sources" element={<Sources />} />
      <Route path="/source/:id" element={<Source />} />
      <Route path="/changes" element={<Changes />} />
      <Route path="/review" element={<Review />} />
      <Route path="/review/:year" element={<Review />} />
      <Route path="/downloads" element={<Downloads />} />
      <Route path="/history" element={<History />} />
      <Route path="/testdata" element={<TestData />} />
      <Route path="/monitoring" element={<Monitoring />} />
      <Route path="/report" element={<Report />} />
      <Route path="/onboard" element={<Onboarding />} />
      <Route path="/payment" element={<Payment />} />
      <Route path="/rescreen" element={<Rescreen />} />
      <Route path="/components" element={<ComponentSheet />} />
    </Routes>
  );
}
