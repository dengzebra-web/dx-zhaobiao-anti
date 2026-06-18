import os
import fitz  # PyMuPDF
import docx

def parse_pdf(file_path: str) -> list:
    """
    解析 PDF 文件，返回每一页的文本和页码
    返回格式: [{"page_num": 1, "text": "..."}]
    """
    if not os.path.exists(file_path):
        raise FileNotFoundError(f"文件不存在: {file_path}")
        
    pages = []
    doc = fitz.open(file_path)
    try:
        for page_num in range(len(doc)):
            page = doc.load_page(page_num)
            text = page.get_text().strip()
            pages.append({
                "page_num": page_num + 1,
                "text": text
            })
    finally:
        doc.close()
    return pages

def parse_docx(file_path: str) -> list:
    """
    按顺序解析 DOCX 文件的段落与表格，并按照约 1000 字划分为逻辑页。
    返回格式: [{"page_num": 1, "text": "..."}]
    """
    if not os.path.exists(file_path):
        raise FileNotFoundError(f"文件不存在: {file_path}")
        
    doc = docx.Document(file_path)
    pages = []
    current_page_text = []
    current_char_count = 0
    page_num = 1
    
    # 按照文档元素在 XML 中的物理顺序进行遍历，确保表格和段落不乱序
    body_elements = doc.element.body
    for element in body_elements:
        text_block = ""
        # 判断是段落还是表格
        if element.tag.endswith('p'):
            p = docx.text.paragraph.Paragraph(element, doc)
            text_block = p.text.strip()
        elif element.tag.endswith('tbl'):
            table = docx.table.Table(element, doc)
            table_rows = []
            for row in table.rows:
                # 提取行中所有单元格文本并去除空格
                row_cells = [cell.text.strip() for cell in row.cells]
                # 清洗合并单元格产生的重复项
                cleaned_cells = []
                for cell in row_cells:
                    if not cleaned_cells or cell != cleaned_cells[-1]:
                        cleaned_cells.append(cell)
                if any(cleaned_cells):
                    table_rows.append(" | ".join(cleaned_cells))
            if table_rows:
                text_block = "[表格内容]\n" + "\n".join(table_rows)
                
        if not text_block:
            continue
            
        current_page_text.append(text_block)
        current_char_count += len(text_block)
        
        # 逻辑分页字数阀值，设为 1000 字
        if current_char_count >= 1000:
            pages.append({
                "page_num": page_num,
                "text": "\n\n".join(current_page_text)
            })
            page_num += 1
            current_page_text = []
            current_char_count = 0
            
    if current_page_text:
        pages.append({
            "page_num": page_num,
            "text": "\n\n".join(current_page_text)
        })
        
    return pages

def extract_document_text(file_path: str) -> list:
    """
    自动判断文件格式并提取文本
    """
    ext = os.path.splitext(file_path)[1].lower()
    if ext == '.pdf':
        return parse_pdf(file_path)
    elif ext in ['.docx', '.doc']:
        # doc 需要先转换，但在纯 python 库中 docx 是标准。这里主要支持 docx。
        return parse_docx(file_path)
    else:
        raise ValueError(f"不支持的文件格式: {ext}。仅支持 .pdf 和 .docx 文件。")

def get_combined_text_with_markers(pages: list) -> str:
    """
    将提取出来的页面列表，合并为带有页码标记的完整文本。
    """
    lines = []
    for page in pages:
        lines.append(f"\n--- PAGE {page['page_num']} ---")
        lines.append(page['text'])
    return "\n".join(lines)
