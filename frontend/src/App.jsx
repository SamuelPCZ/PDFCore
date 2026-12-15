import { useRef, useState } from "react";
import { ArrowDownToLine, Check, FileText, LoaderCircle, X } from "lucide-react";
import { AppShell, ToolGrid, UploadArea } from "./Workspace.jsx";
import { tools } from "./tools.js";
import PdfPreview from "./PdfPreview.jsx";
import ExtractPages from "./ExtractPages.jsx";
import ReorderPages from "./ReorderPages.jsx";
import { downloadPdf, requestPdf } from "./pdfApi.js";

function App() {
  const [page, setPage] = useState("home");
  const [files, setFiles] = useState([]);
  const [isProcessing, setIsProcessing] = useState(false);
  const [status, setStatus] = useState(null);
  const [pagesPerFile, setPagesPerFile] = useState("1");
  const nextFileId = useRef(0);
  const selectedTool = tools.find((tool) => tool.id === page);

  function navigate(nextPage) {
    if (nextPage === page || isProcessing) return;
    setPage(nextPage);
    setFiles([]);
    setStatus(null);
  }

  function addFiles(fileList) {
    const incomingFiles = Array.from(fileList);
    if (!incomingFiles.length) return;

    const pdfFiles = incomingFiles.filter(
      (file) =>
        file.type === "application/pdf" || file.name.toLowerCase().endsWith(".pdf"),
    );
    if (pdfFiles.length !== incomingFiles.length) {
      setStatus({
        type: "error",
        message: "Solo se admiten archivos PDF.",
      });
    } else {
      setStatus(null);
    }

    if (!pdfFiles.length) return;

    if (!selectedTool) setPage("merge");
    const entries = pdfFiles.map((file) => ({ id: nextFileId.current++, file }));
    setFiles((currentFiles) =>
      selectedTool?.id !== "split"
        ? [...currentFiles, ...entries]
        : entries.slice(0, 1),
    );
  }

  function removeFile(idToRemove) {
    setFiles((currentFiles) =>
      currentFiles.filter(({ id }) => id !== idToRemove),
    );
    setStatus(null);
  }

  async function processFiles(event) {
    event.preventDefault();
    if (!selectedTool?.ready || !files.length || isProcessing) return;

    if (selectedTool.id === "merge" && files.length < 2) {
      setStatus({
        type: "error",
        message: "Añade al menos 2 archivos PDF para unirlos.",
      });
      return;
    }

    const formData = new FormData();
    if (selectedTool.id === "merge") {
      files.forEach(({ file }) => formData.append("files", file));
    } else {
      formData.append("file", files[0].file);
      formData.append("pagesPerFile", pagesPerFile);
    }

    setIsProcessing(true);
    setStatus({ type: "loading", message: "Procesando tu documento..." });

    try {
      const response = await requestPdf(selectedTool.id, formData);
      downloadPdf(await response.blob(), selectedTool.id === "merge" ? "pdf-unido.pdf" : "pdf-dividido.zip");
      setStatus({ type: "success", message: "Listo. Tu descarga ha comenzado." });
    } catch (error) {
      setStatus({
        type: "error",
        message:
          error instanceof Error
            ? error.message
            : "No se pudo procesar el PDF. Inténtalo de nuevo.",
      });
    } finally {
      setIsProcessing(false);
    }
  }

  const title = selectedTool?.label ?? "Tus documentos, bajo control.";
  const description = selectedTool?.description ?? "Selecciona una herramienta o sube tus archivos para comenzar.";

  if (page === "extract" || page === "reorder") {
    return (
      <AppShell page={page} onNavigate={navigate}>
        {page === "extract" ? <ExtractPages tool={selectedTool} /> : <ReorderPages tool={selectedTool} />}
      </AppShell>
    );
  }

  return (
    <AppShell page={page} onNavigate={navigate}>
      <div className="workspace-heading">
        <p className="breadcrumb">{selectedTool ? "Herramientas PDF" : "Inicio"}</p>
        <h1>{title}</h1>
        <p className="workspace-description">{description}</p>
      </div>

      <UploadArea key={page} tool={selectedTool} onFiles={addFiles} disabled={isProcessing} />

      {files.length > 0 && (
        <ul className="file-list" aria-label="Archivos seleccionados">
          {files.map(({ id, file }) => (
            <li key={id} className="file-row">
              {selectedTool?.id === "merge" ? <PdfPreview file={file} /> : <FileText size={22} />}
              <span className="file-name" title={file.name}>{file.name}</span>
              <span className="file-size">{(file.size / (1024 * 1024)).toFixed(1)} MB</span>
              <button
                type="button"
                className="icon-button"
                onClick={() => removeFile(id)}
                disabled={isProcessing}
                aria-label={`Quitar ${file.name}`}
              >
                <X size={18} />
              </button>
            </li>
          ))}
        </ul>
      )}

      {status && (
        <p className={`operation-status ${status.type}`} role="status">
          {status.type === "loading" && <LoaderCircle size={18} className="animate-spin" />}
          {status.type === "success" && <Check size={18} />}
          {status.message}
        </p>
      )}

      {selectedTool && (
        <form onSubmit={processFiles} className="operation-controls">
          {selectedTool.id === "split" && (
            <label>
              Páginas por archivo
              <input type="number" min="1" required value={pagesPerFile}
                disabled={isProcessing} onChange={(event) => setPagesPerFile(event.target.value)} />
            </label>
          )}
          <button className="primary-button" disabled={
            isProcessing || files.length < (selectedTool.id === "merge" ? 2 : 1) ||
            (selectedTool.id === "split" &&
              (!Number.isInteger(Number(pagesPerFile)) || Number(pagesPerFile) < 1))
          }>
            {isProcessing ? <LoaderCircle size={20} className="animate-spin" /> : <ArrowDownToLine size={20} />}
            {isProcessing ? "Procesando…" : selectedTool.label}
          </button>
        </form>
      )}

      {!selectedTool && <ToolGrid onNavigate={navigate} />}
    </AppShell>
  );
}

export default App;
