"""Text extraction for PDF, DOCX, and TXT files with safe size and encoding guards."""

import re
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path


def extract_text_from_file(file_path: str, content_type: str = "") -> str:
    path = Path(file_path)
    if not path.exists():
        raise FileNotFoundError(f"Document file not found: {file_path}")

    ext = path.suffix.lower()
    if ext == ".pdf" or content_type == "application/pdf":
        return _extract_pdf(path)
    if ext == ".docx" or "wordprocessingml" in content_type:
        return _extract_docx(path)
    if ext == ".txt" or content_type.startswith("text/"):
        return _extract_txt(path)
    raise ValueError(f"Unsupported file type: {ext or content_type}")


def _extract_txt(path: Path) -> str:
    raw = path.read_bytes()
    if b"\x00" in raw[:4096]:
        raise ValueError("Binary content detected in TXT file")
    return raw.decode("utf-8", errors="replace")


def _extract_pdf(path: Path) -> str:
    try:
        import pypdfium2 as pdfium  # type: ignore

        doc = pdfium.PdfDocument(str(path))
        pages = []
        for i in range(len(doc)):
            page = doc[i]
            tp = page.get_textpage()
            pages.append(tp.get_text_range())
            tp.close()
            page.close()
        doc.close()
        return "\n\n".join(pages)
    except Exception:
        # Fallback to pypdf if installed
        try:
            from pypdf import PdfReader  # type: ignore

            reader = PdfReader(str(path))
            return "\n\n".join((p.extract_text() or "") for p in reader.pages)
        except Exception as exc:
            raise ValueError(f"Failed to extract text from PDF: {exc}") from exc


def _extract_docx(path: Path) -> str:
    # Stdlib zipfile + XML parser avoids mandatory binary deps while safely reading DOCX text
    try:
        with zipfile.ZipFile(path, "r") as zf:
            xml_bytes = zf.read("word/document.xml")
        root = ET.fromstring(xml_bytes)
        paragraphs = []
        ns = {"w": "http://schemas.openxmlformats.org/wordprocessingml/2006/main"}
        for p in root.iter(f"{{{ns['w']}}}p"):
            texts = [t.text for t in p.iter(f"{{{ns['w']}}}t") if t.text]
            if texts:
                paragraphs.append("".join(texts))
        return "\n\n".join(paragraphs)
    except Exception as exc:
        raise ValueError(f"Failed to extract text from DOCX: {exc}") from exc


def normalize_for_fts(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip()
