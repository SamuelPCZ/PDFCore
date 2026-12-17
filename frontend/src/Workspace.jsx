import { useEffect, useRef, useState } from "react";
import {
  BookOpen, ChevronRight, Clock, CloudUpload, CodeXml, FolderClosed, Github,
  House, Layers, LayoutGrid, PanelLeftClose, PanelLeftOpen, Settings, ShieldCheck,
  Star, UserRound,
} from "lucide-react";
import { tools } from "./tools.js";

function NavigationItem({ icon: Icon, label, active, onClick }) {
  return (
    <button type="button" className="navigation-item" onClick={onClick} disabled={!onClick}
      aria-current={active ? "page" : undefined}>
      <Icon size={22} aria-hidden="true" />
      <span>{label}</span>
      {!onClick && <small>Próximamente</small>}
    </button>
  );
}

export function AppShell({ page, onNavigate, children }) {
  const [desktopCollapsed, setDesktopCollapsed] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  const [isMobile, setIsMobile] = useState(() => window.matchMedia("(max-width: 760px)").matches);
  const toggleRef = useRef(null);
  const menuOpen = isMobile ? mobileOpen : !desktopCollapsed;
  const ToggleIcon = menuOpen ? PanelLeftClose : PanelLeftOpen;

  useEffect(() => {
    const media = window.matchMedia("(max-width: 760px)");
    function update(event) {
      setIsMobile(event.matches);
      setMobileOpen(false);
    }
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, []);

  useEffect(() => {
    if (!mobileOpen) return;
    function closeOnEscape(event) {
      if (event.key === "Escape") {
        setMobileOpen(false);
        toggleRef.current?.focus();
      }
    }
    window.addEventListener("keydown", closeOnEscape);
    return () => window.removeEventListener("keydown", closeOnEscape);
  }, [mobileOpen]);

  function navigate(nextPage) {
    onNavigate(nextPage);
    if (mobileOpen) {
      setMobileOpen(false);
      toggleRef.current?.focus();
    }
  }

  return (
    <div className="app-shell" data-menu-open={menuOpen}>
      <header className="app-header">
        <div className="header-brand">
          <button className="brand" type="button" onClick={() => navigate("home")} aria-label="PDFCore, inicio">
            <img className="brand-mark" src="/favicon.png" alt="" width={55} height={54} />
            <span>PDF<span className="brand-accent">Core</span></span>
          </button>
          <button className="icon-button menu-toggle" type="button" ref={toggleRef}
            aria-controls="workspace-navigation" aria-expanded={menuOpen}
            aria-label={menuOpen ? "Plegar menú lateral" : "Abrir menú lateral"}
            onClick={() => isMobile ? setMobileOpen(!mobileOpen) : setDesktopCollapsed(!desktopCollapsed)}>
            <ToggleIcon size={21} />
          </button>
        </div>
        <nav className="header-nav" aria-label="Navegación superior">
          <button type="button" className="header-tools" onClick={() => navigate("home")}>
            <LayoutGrid size={21} /><span>Herramientas</span>
          </button>
          <span className="header-item" title="Documentación de la API próximamente"><CodeXml size={22} /> API</span>
          <span className="header-item" title="Documentación próximamente"><BookOpen size={22} /> Documentación</span>
          <span className="header-divider" aria-hidden="true" />
          <a className="icon-button repository-link" href="https://github.com/SamuelPCZ/PDFCore" aria-label="Repositorio de PDFCore en GitHub">
            <Github size={26} />
          </a>
          <span className="profile-icon" title="Cuenta próximamente"><UserRound size={22} /></span>
        </nav>
      </header>

      {isMobile && mobileOpen && (
        <button className="sidebar-backdrop" type="button" aria-label="Cerrar menú lateral"
          onClick={() => { setMobileOpen(false); toggleRef.current?.focus(); }} />
      )}
      <aside className="sidebar" id="workspace-navigation" hidden={!menuOpen}>
        <nav aria-label="Espacio de trabajo">
          <p className="sidebar-heading">Espacio de trabajo</p>
          <NavigationItem icon={House} label="Inicio" active={page === "home"} onClick={() => navigate("home")} />
          <p className="sidebar-heading documents-heading">Documentos</p>
          {tools.map(({ id, icon, label, ready }) => (
            <NavigationItem key={id} icon={icon} label={label} active={page === id}
              onClick={ready ? () => navigate(id) : undefined} />
          ))}
          <div className="sidebar-group">
            <NavigationItem icon={Clock} label="Recientes" />
            <NavigationItem icon={Star} label="Favoritos" />
          </div>
          <div className="sidebar-group">
            <NavigationItem icon={Settings} label="Configuración" />
          </div>
        </nav>
      </aside>

      <main className="workspace">
        {children}
        <footer className="workspace-footer">
          <span><Layers size={23} /><strong>PDFCore</strong><span>v0.1.0 alfa</span></span>
          <span><ShieldCheck size={20} /> Los archivos se procesan temporalmente.</span>
        </footer>
      </main>
    </div>
  );
}

function formatUploadLimit(bytes) {
  return new Intl.NumberFormat("es", { maximumFractionDigits: 2 }).format(bytes / 1048576) + " MB";
}

export function UploadArea({ tool, onFiles, disabled }) {
  const [limits, setLimits] = useState(null);
  const [limitsFailed, setLimitsFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    fetch("/api/pdf/limits", { signal: controller.signal, cache: "no-store" })
      .then((response) => {
        if (!response.ok) throw new Error();
        return response.json();
      })
      .then(setLimits)
      .catch(() => {
        if (!controller.signal.aborted) setLimitsFailed(true);
      });
    return () => controller.abort();
  }, []);

  const inputRef = useRef(null);
  const dragDepth = useRef(0);
  const [dragging, setDragging] = useState(false);
  const multiple = !tool || tool.id === "merge";

  return (
    <section className="upload-area" data-dragging={dragging}
      aria-label="Cargar archivos PDF"
      onDragEnter={(event) => {
        event.preventDefault();
        if (disabled || !event.dataTransfer.types.includes("Files")) return;
        dragDepth.current += 1;
        setDragging(true);
      }}
      onDragOver={(event) => event.preventDefault()}
      onDragLeave={() => {
        dragDepth.current = Math.max(0, dragDepth.current - 1);
        if (!dragDepth.current) setDragging(false);
      }}
      onDrop={(event) => {
        event.preventDefault();
        dragDepth.current = 0;
        setDragging(false);
        if (!disabled) onFiles(event.dataTransfer.files);
      }}>
      <input ref={inputRef} type="file" accept=".pdf,application/pdf" multiple={multiple}
        hidden disabled={disabled} onChange={(event) => {
          onFiles(event.target.files);
          event.target.value = "";
        }} />
      <CloudUpload className="upload-icon" size={72} strokeWidth={1.65} aria-hidden="true" />
      <h2>{multiple ? "Arrastra tus archivos aquí" : "Arrastra un PDF aquí"}</h2>
      <p>{multiple ? "o selecciona uno o más documentos de tu equipo." : "o selecciona un documento de tu equipo."}</p>
      <button type="button" className="primary-button" disabled={disabled} onClick={() => inputRef.current?.click()}>
        <FolderClosed size={24} aria-hidden="true" /> {multiple ? "Seleccionar archivos" : "Seleccionar archivo"}
      </button>
      <small>
        Formato: PDF
        {limits ? (
          <>
            {limits.maxFileBytes >= 0 && ` · ${formatUploadLimit(limits.maxFileBytes)} por archivo`}
            {limits.maxRequestBytes >= 0 && ` · ${formatUploadLimit(limits.maxRequestBytes)} por solicitud`}
            {multiple && ` · Hasta ${limits.maxMergeFiles} archivos para unir`}
          </>
        ) : limitsFailed ? " · Límites de carga no disponibles" : " · Consultando límites de carga…"}
      </small>
    </section>
  );
}

export function ToolGrid({ onNavigate }) {
  return (
    <section className="tools-section" aria-labelledby="tools-heading">
      <h2 id="tools-heading">Herramientas PDF</h2>
      <div className="tool-grid">
        {tools.filter(({ id }) => id !== "convert").map(({ id, label, description, icon: Icon, color, ready }) => {
          const contents = (
            <>
              <span className="tool-icon" data-color={color}><Icon size={38} strokeWidth={1.85} aria-hidden="true" /></span>
              <span className="tool-copy">
                <strong>{label}</strong>
                <span>{description}</span>
                {!ready && <small>Próximamente</small>}
              </span>
              {ready && <ChevronRight className="tool-arrow" size={21} aria-hidden="true" />}
            </>
          );
          return ready
            ? <button className="tool-card" type="button" key={id} onClick={() => onNavigate(id)}>{contents}</button>
            : <div className="tool-card" key={id}>{contents}</div>;
        })}
      </div>
    </section>
  );
}
