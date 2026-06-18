"""
PDF 文本提取工具 - 供 Java GUI 通过子进程调用
用法: python extract_pdf.py <pdf_path>
输出: JSON 格式的分页文本到 stdout
"""
import sys
import json

def main():
    if len(sys.argv) < 2:
        print(json.dumps({"error": "Usage: python extract_pdf.py <pdf_path>"}), flush=True)
        sys.exit(1)

    file_path = sys.argv[1]

    try:
        import fitz  # PyMuPDF
    except ImportError:
        print(json.dumps({"error": "PyMuPDF (fitz) not installed. Run: pip install pymupdf"}), flush=True)
        sys.exit(1)

    pages = []
    doc = fitz.open(file_path)
    try:
        for i in range(len(doc)):
            page = doc.load_page(i)
            text = page.get_text().strip()
            pages.append({"page_num": i + 1, "text": text})
    finally:
        doc.close()

    print(json.dumps(pages, ensure_ascii=False), flush=True)

if __name__ == "__main__":
    main()
