import { useEffect, useState } from "react";
import { LoaderCircle } from "lucide-react";
import { requestPdf } from "./pdfApi.js";

let previewQueue = Promise.resolve();

export default function PdfPreview({ file }) {
  const [preview, setPreview] = useState({ status: "loading" });

  useEffect(() => {
    const controller = new AbortController();
    const formData = new FormData();
    formData.append("file", file);
    let objectUrl;

    async function loadPreview() {
      try {
        if (controller.signal.aborted) return;
        const response = await requestPdf("preview", formData, controller.signal);
        const blob = await response.blob();
        if (controller.signal.aborted) return;

        objectUrl = URL.createObjectURL(blob);
        setPreview({ status: "ready", url: objectUrl });
      } catch {
        if (!controller.signal.aborted) setPreview({ status: "error" });
      }
    }

    previewQueue = previewQueue.then(loadPreview);
    return () => {
      controller.abort();
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [file]);

  return (
    <div className="flex w-24 shrink-0 items-center justify-center sm:w-28">
      {preview.status === "ready" ? (
        <img
          src={preview.url}
          alt={`Primera página de ${file.name}`}
          className="h-20 w-full rounded border border-slate-200 bg-slate-50 object-contain"
          onError={() => setPreview({ status: "error" })}
        />
      ) : (
        <span role="status" className="flex items-center gap-1.5 text-xs text-slate-600">
          {preview.status === "loading" ? (
            <>
              <LoaderCircle size={15} aria-hidden="true" className="shrink-0 animate-spin" />
              Cargando miniatura…
            </>
          ) : (
            <span className="text-rose-600">No se pudo generar la miniatura.</span>
          )}
        </span>
      )}
    </div>
  );
}

