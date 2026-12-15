import { useEffect, useRef, useState } from "react";
import { ArrowDownToLine, ArrowDownUp, ChevronLeft, ChevronRight, FileText, X } from "lucide-react";
import { UploadArea } from "./Workspace.jsx";
import { downloadPdf, requestPdf } from "./pdfApi.js";

const groupSize = 8;

export default function ReorderPages({ tool }) {
  const request = useRef(null);
  const [file, setFile] = useState(null);
  const [order, setOrder] = useState([]);
  const [offset, setOffset] = useState(0);
  const [status, setStatus] = useState(null);
  const busy = status?.type === "loading";
  const last = Math.min(offset + groupSize, order.length);

  useEffect(() => () => request.current?.abort(), []);

  function reset() {
    request.current?.abort();
    setFile(null);
    setOrder([]);
    setOffset(0);
    setStatus(null);
  }

  async function chooseFile(files) {
    if (!files.length) return;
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
      const { pageCount } = await response.json();
      if (controller.signal.aborted) return;
      setOrder(Array.from({ length: pageCount }, (_, index) => index + 1));
      setStatus(null);
    } catch (error) {
      if (!controller.signal.aborted) setStatus({ type: "error", message: error.message });
    }
  }

  function move(index, direction) {
    const destination = index + direction;
    setOrder((current) => {
      const next = [...current];
      [next[index], next[destination]] = [next[destination], next[index]];
      return next;
    });
    setOffset(Math.floor(destination / groupSize) * groupSize);
    setStatus({ type: "info", message: `Página original ${order[index]} movida a la posición ${destination + 1}.` });
  }

  async function download(event) {
    event.preventDefault();
    if (busy || !order.length) return;
    const controller = new AbortController();
    request.current = controller;
    setStatus({ type: "loading", message: "Reordenando páginas…" });
    const data = new FormData();
    data.append("file", file);
    data.append("order", order.join(","));
    try {
      const response = await requestPdf("reorder", data, controller.signal);
      const blob = await response.blob();
      if (controller.signal.aborted) return;
      downloadPdf(blob, "pdf-reordenado.pdf");
      setStatus({ type: "success", message: "Tu descarga ha comenzado." });
    } catch (error) {
      if (!controller.signal.aborted) setStatus({ type: "error", message: error.message });
    }
  }

  return (
    <section className="extraction">
      <p className="breadcrumb">Herramientas PDF</p>
      <h1><ArrowDownUp aria-hidden="true" /> {tool.label}</h1>
      <p className="workspace-description">{tool.description}</p>
      {!file && <UploadArea tool={tool} onFiles={chooseFile} />}
      {file && (
        <div className="extraction-file file-row">
          <FileText size={26} aria-hidden="true" />
          <div className="file-name">
            <strong title={file.name}>{file.name}</strong>
            {order.length > 0 && <span>{order.length} {order.length === 1 ? "página" : "páginas"}</span>}
          </div>
          <button className="icon-button" type="button" onClick={reset} aria-label="Quitar PDF"><X size={20} /></button>
        </div>
      )}
      {order.length > 0 && (
        <form onSubmit={download}>
          <p className="range-summary">Usa las flechas para mover una página una posición.</p>
          <ol start={offset + 1} className="extraction-pages" aria-label="Nuevo orden de páginas">
            {order.slice(offset, last).map((page, position) => {
              const index = offset + position;
              return (
                <li key={page}>
                  <span className="page-sheet" aria-hidden="true"><FileText strokeWidth={1.3} /></span>
                  <strong>Posición {index + 1}</strong>
                  <span>Página original {page}</span>
                  <div className="page-move">
                    <button type="button" className="icon-button" disabled={busy || index === 0}
                      aria-label={`Mover página ${page} hacia el inicio`} onClick={() => move(index, -1)}>
                      <ChevronLeft size={20} />
                    </button>
                    <button type="button" className="icon-button" disabled={busy || index === order.length - 1}
                      aria-label={`Mover página ${page} hacia el final`} onClick={() => move(index, 1)}>
                      <ChevronRight size={20} />
                    </button>
                  </div>
                </li>
              );
            })}
          </ol>
          {order.length > groupSize && (
            <div className="page-pagination">
              <button type="button" className="icon-button" aria-label="Grupo anterior"
                disabled={!offset} onClick={() => setOffset(offset - groupSize)}><ChevronLeft size={20} /></button>
              <span>Posiciones {offset + 1}–{last} de {order.length}</span>
              <button type="button" className="icon-button" aria-label="Grupo siguiente"
                disabled={last === order.length} onClick={() => setOffset(last)}><ChevronRight size={20} /></button>
            </div>
          )}
          <button className="primary-button" disabled={busy}><ArrowDownToLine size={20} /> Descargar PDF</button>
        </form>
      )}
      {status && <p className={`operation-status ${status.type}`} role="status">{status.message}</p>}
    </section>
  );
}
