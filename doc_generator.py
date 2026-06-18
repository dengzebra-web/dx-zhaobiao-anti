import re
import os
import docx
from docx.shared import Pt, Inches, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement, parse_xml
from docx.oxml.ns import nsdecls, qn

def clean_md_inline(text: str) -> str:
    """
    清洗行内 markdown 标记，如单星号或反引号
    """
    # 移除单星号斜体
    text = re.sub(r'(?<!\*)\*(?!\*)(.*?)(?<!\*)\*(?!\*)', r'\1', text)
    # 移除反引号
    text = text.replace('`', '')
    # 移除 emoji
    # text = re.sub(r'[^\u4e00-\u9fa5a-zA-Z0-9\s\p{P}]', '', text) # 针对繁琐符号做清洗
    return text.strip()

def add_formatted_paragraph(doc, text: str, style=None, left_indent=None):
    """
    解析段落中的加粗并写入 Word
    """
    p = doc.add_paragraph(style=style)
    if left_indent:
        p.paragraph_format.left_indent = left_indent
        
    p.paragraph_format.space_after = Pt(6)
    p.paragraph_format.line_spacing = 1.25
    
    # 正则切分 **加粗**
    parts = re.split(r'(\*\*.*?\*\*)', text)
    for part in parts:
        if part.startswith('**') and part.endswith('**'):
            bold_content = part[2:-2]
            run = p.add_run(clean_md_inline(bold_content))
            run.font.bold = True
        else:
            if part:
                p.add_run(clean_md_inline(part))
    return p

def set_cell_background(cell, fill_hex):
    """
    设置表格单元格背景色
    """
    shading_elm = parse_xml(f'<w:shd {nsdecls("w")} w:fill="{fill_hex}"/>')
    cell._tc.get_or_add_tcPr().append(shading_elm)

def generate_docx_from_markdown(markdown_text: str, output_path: str, title: str = "招标解析报告"):
    """
    核心转换引擎：Markdown 字符串 -> 结构化 Word 文档
    """
    doc = docx.Document()
    
    # 页面边距设置
    sections = doc.sections
    for section in sections:
        section.top_margin = Inches(1)
        section.bottom_margin = Inches(1)
        section.left_margin = Inches(1)
        section.right_margin = Inches(1)
        
    # 定义全局默认中文字体 (微软雅黑)
    style_normal = doc.styles['Normal']
    font = style_normal.font
    font.name = '微软雅黑'
    font.size = Pt(10.5)
    font.color.rgb = RGBColor(30, 41, 59) # 深蓝灰色，比纯黑更高级
    
    # 写入大标题
    p_title = doc.add_paragraph()
    p_title.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p_title.paragraph_format.space_after = Pt(20)
    run_title = p_title.add_run(title)
    run_title.font.name = '微软雅黑'
    run_title.font.size = Pt(22)
    run_title.font.bold = True
    run_title.font.color.rgb = RGBColor(15, 23, 42)
    
    lines = markdown_text.split('\n')
    in_table = False
    table_headers = []
    table_rows = []
    
    i = 0
    while i < len(lines):
        line = lines[i]
        trimmed = line.strip()
        
        # 1. 解析 Markdown 表格
        if trimmed.startswith('|'):
            # 分割线如 | :--- | :--- |
            if '---' in trimmed:
                i += 1
                continue
                
            cells = [c.strip() for c in trimmed.split('|')[1:-1]]
            if not in_table:
                in_table = True
                table_headers = cells
                table_rows = []
            else:
                table_rows.append(cells)
            i += 1
            continue
        else:
            # 如果退出表格区块，渲染收集到的表格
            if in_table:
                if table_headers or table_rows:
                    num_cols = len(table_headers) if table_headers else (len(table_rows[0]) if table_rows else 1)
                    num_rows = (1 if table_headers else 0) + len(table_rows)
                    
                    word_table = doc.add_table(rows=num_rows, cols=num_cols)
                    word_table.style = 'Table Grid'
                    word_table.autofit = True
                    
                    row_idx = 0
                    # 渲染表头
                    if table_headers:
                        hdr_cells = word_table.rows[0].cells
                        for col_idx, text in enumerate(table_headers[:num_cols]):
                            hdr_cells[col_idx].text = ""
                            p = hdr_cells[col_idx].paragraphs[0]
                            p.paragraph_format.space_after = Pt(2)
                            p.paragraph_format.space_before = Pt(2)
                            run = p.add_run(clean_md_inline(text))
                            run.font.bold = True
                            run.font.size = Pt(9.5)
                            run.font.color.rgb = RGBColor(255, 255, 255)
                            # 设置表头深色底色 (RGB: 30, 41, 59 - 相当于 slate-800)
                            set_cell_background(hdr_cells[col_idx], "1E293B")
                        row_idx = 1
                        
                    # 渲染数据行
                    for row_data in table_rows:
                        # 确保不超出列限制
                        if len(row_data) < num_cols:
                            row_data += [''] * (num_cols - len(row_data))
                        row_cells = word_table.rows[row_idx].cells
                        
                        # 斑马纹交替底色
                        bg_color = "F8FAFC" if row_idx % 2 == 0 else "FFFFFF"
                        
                        for col_idx, text in enumerate(row_data[:num_cols]):
                            row_cells[col_idx].text = ""
                            p = row_cells[col_idx].paragraphs[0]
                            p.paragraph_format.space_after = Pt(2)
                            p.paragraph_format.space_before = Pt(2)
                            
                            # 判定内容是否有加粗
                            parts = re.split(r'(\*\*.*?\*\*)', text)
                            for part in parts:
                                if part.startswith('**') and part.endswith('**'):
                                    bold_content = part[2:-2]
                                    run = p.add_run(clean_md_inline(bold_content))
                                    run.font.bold = True
                                else:
                                    if part:
                                        p.add_run(clean_md_inline(part))
                                        
                            for run in p.runs:
                                run.font.size = Pt(9)
                                
                            set_cell_background(row_cells[col_idx], bg_color)
                        row_idx += 1
                        
                    # 增加表格后间距
                    p_spacer = doc.add_paragraph()
                    p_spacer.paragraph_format.space_before = Pt(6)
                    p_spacer.paragraph_format.space_after = Pt(0)
                    p_spacer.paragraph_format.line_spacing = Pt(1)
                    
                in_table = False
                table_headers = []
                table_rows = []
                
        # 2. 解析标题 (Heading)
        if trimmed.startswith('#'):
            level = 0
            while level < len(trimmed) and trimmed[level] == '#':
                level += 1
            heading_text = trimmed[level:].strip()
            
            p = doc.add_paragraph()
            p.paragraph_format.space_before = Pt(12)
            p.paragraph_format.space_after = Pt(6)
            p.paragraph_format.keep_with_next = True
            
            run = p.add_run(clean_md_inline(heading_text))
            run.font.name = '微软雅黑'
            run.font.bold = True
            
            if level == 1:
                run.font.size = Pt(16)
                run.font.color.rgb = RGBColor(99, 102, 241) # Indigo
            elif level == 2:
                run.font.size = Pt(13)
                run.font.color.rgb = RGBColor(6, 182, 212) # Cyan
            else:
                run.font.size = Pt(11.5)
                run.font.color.rgb = RGBColor(15, 23, 42) # Slate-900
                
            i += 1
            continue
            
        # 3. 解析引用块 (Blockquote / Warning banner)
        if trimmed.startswith('>'):
            quote_text = trimmed[1:].strip()
            # 过滤 markdown-alert 标记
            quote_text = re.sub(r'^\[!(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]', '', quote_text).strip()
            
            p = add_formatted_paragraph(doc, quote_text, left_indent=Inches(0.4))
            for run in p.runs:
                run.font.italic = True
                run.font.color.rgb = RGBColor(100, 116, 139) # slate-500
            i += 1
            continue
            
        # 4. 解析复选框列表
        is_chk = False
        for prefix in ['- [ ]', '- [x]', '* [ ]', '* [x]']:
            if trimmed.startswith(prefix):
                checked = 'x' in prefix.lower()
                text = trimmed[len(prefix):].strip()
                p = doc.add_paragraph(style='List Bullet')
                p.paragraph_format.space_after = Pt(4)
                
                # 用方框字符仿真复选框
                box_run = p.add_run("☒  " if checked else "☐  ")
                box_run.font.bold = True
                box_run.font.color.rgb = RGBColor(99, 102, 241) if checked else RGBColor(100, 116, 139)
                
                # 写入文本
                parts = re.split(r'(\*\*.*?\*\*)', text)
                for part in parts:
                    if part.startswith('**') and part.endswith('**'):
                        bold_content = part[2:-2]
                        run = p.add_run(clean_md_inline(bold_content))
                        run.font.bold = True
                    else:
                        if part:
                            p.add_run(clean_md_inline(part))
                is_chk = True
                break
        if is_chk:
            i += 1
            continue
            
        # 5. 解析普通无序列表
        if trimmed.startswith('- ') or trimmed.startswith('* '):
            text = trimmed[2:].strip()
            p = doc.add_paragraph(style='List Bullet')
            p.paragraph_format.space_after = Pt(4)
            
            parts = re.split(r'(\*\*.*?\*\*)', text)
            for part in parts:
                if part.startswith('**') and part.endswith('**'):
                    bold_content = part[2:-2]
                    run = p.add_run(clean_md_inline(bold_content))
                    run.font.bold = True
                else:
                    if part:
                        p.add_run(clean_md_inline(part))
            i += 1
            continue
            
        # 6. 解析有序列表
        num_match = re.match(r'^(\d+)\.\s+(.+)$', trimmed)
        if num_match:
            text = num_match.group(2).strip()
            p = doc.add_paragraph(style='List Number')
            p.paragraph_format.space_after = Pt(4)
            
            parts = re.split(r'(\*\*.*?\*\*)', text)
            for part in parts:
                if part.startswith('**') and part.endswith('**'):
                    bold_content = part[2:-2]
                    run = p.add_run(clean_md_inline(bold_content))
                    run.font.bold = True
                else:
                    if part:
                        p.add_run(clean_md_inline(part))
            i += 1
            continue
            
        # 7. 普通文本段落
        if trimmed:
            add_formatted_paragraph(doc, trimmed)
            
        i += 1
        
    doc.save(output_path)

if __name__ == "__main__":
    import sys
    if len(sys.argv) < 3:
        print("Usage: python doc_generator.py <markdown_file_path> <output_docx_path> [title]")
        sys.exit(1)
        
    md_path = sys.argv[1]
    docx_path = sys.argv[2]
    title = sys.argv[3] if len(sys.argv) > 3 else "招标解析报告"
    
    try:
        with open(md_path, 'r', encoding='utf-8') as f:
            md_text = f.read()
        generate_docx_from_markdown(md_text, docx_path, title)
        print("SUCCESS", flush=True)
    except Exception as e:
        print(f"ERROR: {str(e)}", flush=True)
        sys.exit(1)

