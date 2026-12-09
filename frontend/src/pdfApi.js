export async function requestPdf(action, formData, signal) {
  const response = await fetch(`/api/pdf/${action}`, { method: "POST", body: formData, signal });
  if (!response.ok) {
    const detail = response.headers.get("content-type")?.startsWith("text/plain")
      ? (await response.text()).trim()
      : "";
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
