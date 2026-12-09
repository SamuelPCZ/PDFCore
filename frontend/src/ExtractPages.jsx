import { useEffect, useRef, useState } from "react";
import { ArrowDownToLine, Check, ChevronLeft, ChevronRight, FileText, LoaderCircle, Scissors, X } from "lucide-react";
import { downloadPdf, requestPdf } from "./pdfApi.js";
import { UploadArea } from "./Workspace.jsx";

const pagesPerGroup = 8;

function PageGrid({ file, pageCount, start, end }) {
  const [offset, setOffset] = useState(0);
  const [preview, setPreview] = useState(null);
  const last = Math.min(offset + pagesPerGroup, pageCount);
  const currentPreview = preview?.offset === offset ? preview : null;

  useEffect(() => {
    const controller = new AbortController();
    const data = new FormData();
    data.append("file", file);
    data.append("startPage", String(offset + 1));

    async function loadImages() {
      try {
        const response = await requestPdf("page-previews", data, controller.signal);
        const { images } = await response.json();
        if (!controller.signal.aborted) setPreview({ offset, images });
      } catch {
        if (!controller.signal.aborted) setPreview({ offset, error: true });
      }
    }

    loadImages();
    return () => controller.abort();
  }, [file, offset]);

  return (
    <>
      {!currentPreview && <p className="range-summary" role="status">Cargando miniaturas…</p>}
      {currentPreview?.error && (
        <p className="operation-status error" role="status">No se pudieron cargar las miniaturas.</p>
      )}
      <ul className="extraction-pages" aria-label="Páginas del documento">
        {Array.from({ length: last - offset }, (_, index) => {
          const page = offset + index + 1;
          const selected = page >= start && page <= end;
          return (
            <li key={page} data-included={selected}>
              <span className="page-sheet">
                {currentPreview?.images?.[index]
                  ? <img src={`data:image/png;base64,${currentPreview.images[index]}`} alt="" />
                  : <FileText strokeWidth={1.3} aria-hidden="true" />}
                {selected && <Check className="page-check" size={20} strokeWidth={3} aria-hidden="true" />}
              </span>
              Página {page}<span className="sr-only">{selected ? ", incluida" : ", excluida"}</span>
            </li>
          );
        })}
      </ul>
      {pageCount > pagesPerGroup && (
        <div className="page-pagination">
          <button type="button" className="icon-button" aria-label="Grupo anterior"
            disabled={!offset} onClick={() => setOffset(offset - pagesPerGroup)}><ChevronLeft size={20} /></button>
          <span>Páginas {offset + 1}–{last} de {pageCount}</span>
          <button type="button" className="icon-button" aria-label="Grupo siguiente"
            disabled={last >= pageCount} onClick={() => setOffset(last)}><ChevronRight size={20} /></button>
        </div>
      )}
    </>
  );
}

export default function ExtractPages({ tool }) {
  const request = useRef(null);
  const [file, setFile] = useState(null);
  const [pageCount, setPageCount] = useState(0);
  const [start, setStart] = useState("1");
  const [end, setEnd] = useState("1");
  const [status, setStatus] = useState(null);
  const busy = status?.type === "loading";
  const from = Number(start);
  const to = Number(end);
  const valid = Number.isInteger(from) && Number.isInteger(to) && from >= 1 && from <= to && to <= pageCount;

  useEffect(() => () => request.current?.abort(), []);

  function reset() {
    request.current?.abort();
    setFile(null);
    setPageCount(0);
    setStatus(null);
  }

  async function chooseFile(files) {
    if (!files.length) return;
    reset();
    const selected = files[0];
    if (files.length !== 1 ||
      (selected.type !== "application/pdf" && !selected.name.toLowerCase().endsWith(".pdf"))) {
      setStatus({ type: "error", message: "Selecciona un solo archivo PDF." });
      return;
    }

    const controller = new AbortController();
    request.current = controller;
    setFile(selected);
    setStatus({ type: "loading", message: "Leyendo el documento…" });
    const data = new FormData();
    data.append("file", selected);
    try {
      const response = await requestPdf("page-count", data, controller.signal);
      const info = await response.json();
      if (controller.signal.aborted) return;
      setPageCount(info.pageCount);
      setStart("1");
      setEnd(String(info.pageCount));
      setStatus(null);
    } catch (error) {
      if (!controller.signal.aborted) setStatus({ type: "error", message: error.message });
    }
  }

  async function extract(event) {
    event.preventDefault();
    if (!valid || busy) return;
    const controller = new AbortController();
    request.current = controller;
    setStatus({ type: "loading", message: "Extrayendo páginas…" });
    const data = new FormData();
    data.append("file", file);
    data.append("startPage", String(from));
    data.append("endPage", String(to));
    try {
      const response = await requestPdf("extract", data, controller.signal);
      const blob = await response.blob();
      if (controller.signal.aborted) return;
      downloadPdf(blob, `paginas-${from}-${to}.pdf`);
      setStatus({ type: "success", message: "Tu descarga ha comenzado." });
    } catch (error) {
      if (!controller.signal.aborted) setStatus({ type: "error", message: error.message });
    }
  }

  return (
    <section className="extraction">
      <p className="breadcrumb">Herramientas PDF</p>
      <h1><Scissors aria-hidden="true" /> {tool.label}</h1>
      <p className="workspace-description">{tool.description}</p>
      {!file && <UploadArea tool={tool} onFiles={chooseFile} />}
      {file && (
        <div className="extraction-file file-row">
          <FileText size={26} aria-hidden="true" />
          <div className="file-name">
            <strong title={file.name}>{file.name}</strong>
            {pageCount > 0 && <span>{pageCount} {pageCount === 1 ? "página" : "páginas"}</span>}
          </div>
          {pageCount > 0 && <Check size={20} className="extraction-verified" aria-label="PDF leído" />}
          <button className="icon-button" type="button" onClick={reset} aria-label="Quitar PDF"><X size={20} /></button>
        </div>
      )}
      {pageCount > 0 && (
        <form onSubmit={extract} className="extraction-form">
          <div className="range-fields">
            <label>Desde la página
              <input required type="number" min="1" max={pageCount} step="1" value={start}
                disabled={busy} onChange={(event) => { setStart(event.target.value); setStatus(null); }} />
            </label>
            <label>Hasta la página
              <input required type="number" min="1" max={pageCount} step="1" value={end}
                disabled={busy} onChange={(event) => { setEnd(event.target.value); setStatus(null); }} />
            </label>
          </div>
          <p className="range-summary" aria-live="polite">
            {valid ? `${to - from + 1} ${to === from ? "página seleccionada" : "páginas seleccionadas"}`
              : `Indica un rango ascendente entre 1 y ${pageCount}.`}
          </p>
          <PageGrid file={file} pageCount={pageCount} start={valid ? from : 0} end={valid ? to : 0} />
          <button className="primary-button" disabled={!valid || busy}>
            {busy ? <LoaderCircle size={20} className="animate-spin" /> : <ArrowDownToLine size={20} />}
            Descargar PDF
          </button>
        </form>
      )}
      {status && (
        <p className={`operation-status ${status.type}`} role="status">
          {busy && <LoaderCircle size={18} className="animate-spin" />}
          {status.message}
        </p>
      )}
    </section>
  );
}
