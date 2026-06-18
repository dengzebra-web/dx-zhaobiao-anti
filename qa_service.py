import os
import re
from dotenv import load_dotenv
from analyzer import call_llm

# 简单的中文分词与关键字检索
def get_keywords(text: str) -> list:
    """
    提取查询文本中的关键字（过滤常见无意义字符和助词）
    """
    # 移除非中文字符和数字，只保留词语
    cleaned = re.sub(r'[^\u4e00-\u9fa5a-zA-Z0-9]', ' ', text)
    words = cleaned.split()
    
    # 常见无用助词过滤
    stop_words = {'的', '了', '和', '是', '在', '我', '有', '一', '个', '这', '不', '我们', '你们', '他们', '如何', '怎么', '什么', '为什么', '吗', '吧', '呢', '以及', '关于', '对于'}
    keywords = [w for w in words if w not in stop_words and len(w) > 1]
    
    # 如果过滤后为空，退而求其次使用原分词
    if not keywords:
        keywords = [w for w in words if w]
    return keywords

def retrieve_relevant_pages(pages: list, query: str, top_k: int = 10) -> list:
    """
    根据关键字出现频次，检索最相关的页面
    pages 格式: [{"page_num": 1, "text": "..."}]
    """
    keywords = get_keywords(query)
    if not keywords:
        # 如果没有提取到任何关键字，默认返回前 k 页
        return pages[:top_k]
        
    page_scores = []
    for page in pages:
        score = 0
        text = page['text'].lower()
        for kw in keywords:
            # 关键字出现次数作为评分，连续匹配或完全包含加分
            count = text.count(kw.lower())
            score += count * len(kw) # 越长的关键词权重越高
            
        page_scores.append((page, score))
        
    # 按得分从高到低排序，过滤得分为 0 的页（除非数量不足）
    page_scores.sort(key=lambda x: x[1], reverse=True)
    
    results = []
    for page, score in page_scores[:top_k]:
        results.append(page)
        
    # 按照页码顺序重新排序，保持阅读连贯性
    results.sort(key=lambda x: x['page_num'])
    return results

QA_SYSTEM_PROMPT = """你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。
请基于用户提供的新招标文件相关内容，专业、客观地回答用户的提问。

【工作准则】
1. 你的解答必须基于给出的标书文档内容，结合实际招投标经验进行专业解读。
2. 强可溯源：在回答中，**必须**指明你引用的条款所在的页码，格式为：【第X页】或【PAGE X】。
3. 如果文档中确实不包含相关信息，请明确告知用户“根据当前招标文件文本，未检索到相关要求”，并根据经验给出合规防范建议，切勿凭空编造事实。
4. 保持严肃、专业的专家口吻，排版清晰易读。
"""

def answer_document_query(query: str, pages: list, provider: str = None, model: str = None) -> str:
    """
    文档问答核心函数
    """
    load_dotenv()
    selected_provider = provider or os.getenv("AI_PROVIDER", "gemini").lower()
    
    # 根据提供商决定是全量输入还是检索输入
    # Gemini 有 1M 以上 context window，我们全量传入；其他小模型做相关度检索
    if selected_provider == "gemini":
        # 合并所有页面文本
        context_lines = []
        for p in pages:
            context_lines.append(f"\n--- PAGE {p['page_num']} ---\n{p['text']}")
        context_text = "\n".join(context_lines)
    else:
        # 检索出最相关的 8-10 页
        relevant_pages = retrieve_relevant_pages(pages, query, top_k=8)
        context_lines = []
        for p in relevant_pages:
            context_lines.append(f"\n--- PAGE {p['page_num']} ---\n{p['text']}")
        context_text = "\n".join(context_lines)
        
    user_prompt = f"""【招标文件相关内容】
{context_text}

【用户的问题】
{query}

请基于上述内容，以招投标专家的身份进行针对性的合规解答，并标明出处（页码）："""
    
    try:
        response = call_llm(QA_SYSTEM_PROMPT, user_prompt, provider=selected_provider, model=model)
        return response
    except Exception as e:
        return f"提问处理失败: {type(e).__name__} - {e}"
