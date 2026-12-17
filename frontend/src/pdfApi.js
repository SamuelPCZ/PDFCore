let csrfRequest;

function csrfHeaders() {
  if (!csrfRequest) {
    csrfRequest = fetch("/api/csrf", { cache: "no-store" }).then(async (response) => {
      if (response.status === 204) return {};
      if (!response.ok) throw new Error("No se pudo validar el acceso a PDFCore. Recarga la página.");
      const { headerName, token } = await response.json();
      return { [headerName]: token };
    }).finally(() => { csrfRequest = undefined; });
  }
  return csrfRequest;
}

export async function requestPdf(action, formData, signal) {
  signal?.throwIfAborted();
  const headers = await csrfHeaders();
  const response = await fetch(`/api/pdf/${action}`, { method: "POST", body: formData, headers, signal });
  if (!response.ok) {
    const detail = response.headers.get("content-type")?.startsWith("text/plain")
      ? (await response.text()).trim()
      : "";
    if (response.status === 403) throw new Error("La validación de seguridad expiró. Vuelve a intentar la operación.");
    throw new Error(detail || (response.status === 413
      ? "El archivo supera el límite de carga."
      : "No se pudo procesar el PDF. Inténtalo de nuevo."));
  }
  return response;
}

export function downloadPdf(blob, filename) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}
