import { ArrowDownUp, Image, Layers, Minimize2, PenLine, Repeat2, Scissors } from "lucide-react";

export const tools = [
  { id: "merge", label: "Unir PDF", description: "Combina varios PDF en un solo documento.", icon: Layers, color: "violet", ready: true },
  { id: "split", label: "Dividir PDF", description: "Divide un PDF en varios archivos.", icon: Scissors, color: "orange", ready: true },
  { id: "extract", label: "Extraer páginas", description: "Descarga un nuevo PDF con el rango de páginas que elijas.", icon: Scissors, color: "blue", ready: true },
  { id: "reorder", label: "Reordenar páginas", description: "Cambia el orden de las páginas de tu PDF.", icon: ArrowDownUp, color: "blue", ready: true },
  { id: "compress", label: "Comprimir PDF", description: "Reduce el tamaño del archivo PDF.", icon: Minimize2, color: "green" },
  { id: "convert", label: "Convertir PDF", description: "Convierte un PDF a Word.", icon: Repeat2, color: "blue" },
  { id: "image", label: "PDF a imagen", description: "Convierte tus páginas en imágenes (PNG, JPG).", icon: Image, color: "pink" },
  { id: "sign", label: "Firmar PDF", description: "Añade tu firma digital a un documento.", icon: PenLine, color: "red" },
];
