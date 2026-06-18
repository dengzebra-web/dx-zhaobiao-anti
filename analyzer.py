import os
import time
import requests
import json
from dotenv import load_dotenv

# 统一大模型调用接口
def call_llm(system_prompt: str, user_prompt: str, provider: str = None, model: str = None) -> str:
    """
    统一模型调用入口，支持 Gemini (Vertex / API Key) 以及 OpenAI 兼容接口 (DeepSeek, SiliconFlow等)
    """
    load_dotenv()
    if not provider:
        provider = os.getenv("AI_PROVIDER", "gemini").lower()
        
    if provider == "gemini":
        try:
            from google import genai
            from google.genai import types
        except ImportError:
            raise ImportError("请确保安装了 google-genai 库: pip install google-genai")
            
        use_vertex = os.getenv("GEMINI_USE_VERTEX", "false").lower() == "true"
        project = os.getenv("GEMINI_VERTEX_PROJECT", "")
        location = os.getenv("GEMINI_VERTEX_LOCATION", "global")
        api_key = os.getenv("GEMINI_API_KEY", "")
        
        if not model:
            model = os.getenv("GEMINI_MODEL", "gemini-2.0-flash")
            
        http_options = types.HttpOptions(timeout=600 * 1000) # 10分钟超时限制
        
        if use_vertex:
            if not project:
                raise ValueError("使用 Vertex AI 模式必须配置 GEMINI_VERTEX_PROJECT")
            client = genai.Client(
                vertexai=True, 
                project=project, 
                location=location,
                http_options=http_options
            )
        else:
            if not api_key:
                raise ValueError("使用 API Key 模式必须配置 GEMINI_API_KEY")
            client = genai.Client(api_key=api_key, http_options=http_options)
            
        response = client.models.generate_content(
            model=model,
            contents=user_prompt,
            config=types.GenerateContentConfig(
                system_instruction=system_prompt,
                max_output_tokens=8192,
                temperature=0.2, # 降低随机性以获取高精度提取
            )
        )
        return response.text
        
    # OpenAI 兼容接口处理 (DeepSeek, SiliconFlow, OpenAI 等)
    else:
        api_key = ""
        base_url = ""
        if provider == "deepseek":
            api_key = os.getenv("DEEPSEEK_API_KEY", "")
            base_url = os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1")
            model = model or os.getenv("DEEPSEEK_MODEL", "deepseek-chat")
        elif provider == "siliconflow":
            api_key = os.getenv("SILICONFLOW_API_KEY", "")
            base_url = os.getenv("SILICONFLOW_BASE_URL", "https://api.siliconflow.cn/v1")
            model = model or os.getenv("SILICONFLOW_MODEL", "deepseek-ai/DeepSeek-V3")
        elif provider == "openai":
            api_key = os.getenv("OPENAI_API_KEY", "")
            base_url = os.getenv("OPENAI_BASE_URL", "https://api.openai.com/v1")
            model = model or os.getenv("OPENAI_MODEL", "gpt-4o-mini")
        else:
            raise ValueError(f"不支持的 AI 提供商: {provider}")
            
        if not api_key:
            raise ValueError(f"提供商 {provider} 未配置 API Key")
            
        url = f"{base_url.rstrip('/')}/chat/completions"
        headers = {
            "Content-Type": "application/json",
            "Authorization": f"Bearer {api_key}"
        }
        
        payload = {
            "model": model,
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt}
            ],
            "temperature": 0.2,
            "max_tokens": 4096
        }
        
        # 兼容处理 SiliconFlow/DeepSeek 超长上下文
        # 很多第三方平台可能不支持 4096 以上的生成上限，故使用保守设定
        resp = requests.post(url, headers=headers, json=payload, timeout=300)
        resp.raise_for_status()
        return resp.json()["choices"][0]["message"]["content"]


# ==========================================
# 阶段 1：合规与风险拦截分析 (Parts 1, 2, 4, 6)
# ==========================================
STAGE1_SYSTEM = """你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。你深谙《中华人民共和国招标投标法》、《中华人民共和国政府采购法实施条例》、电子招投标规则。
你的任务是对上传的招标文件进行第一阶段的深度解析，重点在于项目画像、废标红线、资格门槛和商务条款风险。

【工作准则】
1. 拒绝流于表面，所有风险分析必须给出明确的“响应策略”与“防御建议”。
2. 证据链闭环：解析出的所有废标点、资格、商务要求，**必须**在表格或描述中注明：【所在章节】、【具体页码】及【招标文件原文引用】。
   注意：文档正文已在段落中标记了 --- PAGE X ---，请务必根据此标记提取精确的页码！
3. 风险量化评级：明确标注风险级别为：
   ***【致命风险】**：直接导致废标、一票否决或法律违规项。
   ***【高风险】**：极易扣分、存在长尾商业陷阱或高度疑似排他性控标项。
   ***【中/低风险】**：常规商务/技术偏离扣分项、履约有一定难度的条款。
4. 废标条款绝对优先：凡是涉及签字盖章、密封装订、硬性资质、标★或▲实质性响应条款，必须详尽列出。

【输出格式】
你仅输出报告的以下四个部分，不需要输出其他部分。请使用清晰的 Markdown 格式：

### 第一部分：项目总体画像与大局观
> **系统提示：本部分用于项目团队快速了解项目基本盘，评估是否参与投标（Go/No-Go 决策）。**

| 核心维度 | 招标文件规定内容 | 专家深度解读 / 战略建议 |
| :--- | :--- | :--- |
| **项目名称 / 招标编号** | [填入内容] | - |
| **招标人 / 招标代理** | [填入内容] | 分析招标人属性（如央企、政府、高校），判断其合规倾向。 |
| **项目预算 / 最高限价** | [填入内容] | 注意是否存在分项限价或单价限价。 |
| **采购方式 / 评标办法** | [填入内容] | 明确是 [综合评分法 / 最低价中标法]，判断技术与价格的博弈空间。 |
| **投标截止 / 开标时间** | [填入内容] | 明确倒计时，提示是否需要准备澄清提问。 |
| **服务周期 / 实施地点** | [填入内容] | 评估交付工期是否异常紧张，是否存在多地协同成本。 |
| **标段划分情况** | [填入内容] | 是否允许兼投兼中，我司主攻哪个标段。 |

* **【画像总结】** 
  * **项目类型与规模：** [例如：中等规模的信息化系统集成项目]
  * **重点竞争方向：** [例如：本项目的核心竞争点在于底层的自主可控能力与项目经理的同类业绩评分]

---

### 第二部分：废标风险硬拦截（生死存亡线）
> **【绝对警告】以下内容属于“一票否决”项，任何一项未满足直接导致废标！请项目组逐一核对负责人。**

#### 1. 形式与装订废标风险
* **签字盖章硬性要求：** [明确指出哪些地方必须法人手签、哪些用公章/电子章、是否要求骑缝章、具体页码。]
* **装订与密封暗坑：** [正副本数量、是否要求分册装订（如商务技术分开）、外包装标签、U盘/光盘密封要求。页码：XX]
* **报价废标红线：** [如：漏报分项、报价超出限价、大写与小写不一致、零元报价等处理规则。页码：XX]

#### 2. 文本废标条款逐条提炼
| 序号 | 所在章节/页码 | 招标文件废标原文 | 废标触发条件与防范策略 |
| :--- | :--- | :--- | :--- |
| [序号] | [章节/页码] | [原文引用] | [如何确保100%不触发该条款] |

---

### 第四部分：资格条件与准入门槛解析
> **系统提示：审查我司是否具备合法的投标资格。**

| 资格要求细则 | 招标文件具体规定 | 必须提供的证明材料（附页码） | 属性判断（一票否决/可替代/可解释） |
| :--- | :--- | :--- | :--- |
| **基本资格** | 营业执照、财务审计、纳税社保等 | [证明材料，页码XX] | 一票否决 |
| **特定行业资质** | [特定资质如：等保、安全证书] | [具体证书名称，页码XX] | [判断是否为硬性门槛] |
| **联合体规定** | [接受/不接受联合体投标] | [格式要求，页码XX] | 一票否决 |

---

### 第六部分：商务条款与履约长尾陷阱解析
> **系统提示：防范“中标容易交付难”，卡死项目的法律与财务边界。**

| 商务维度 | 招标文件核心条款（含页码） | 风险等级 | 专家避坑提示 / 防御性应答建议 |
| :--- | :--- | :--- | :--- |
| **付款方式** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |
| **验收要求** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |
| **违约责任 / 赔偿** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |
| **知识产权 / 保密** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |
"""


# ==========================================
# 阶段 2：评分解构与技术倾向透视 (Parts 3, 5, 7, 8)
# ==========================================
STAGE2_SYSTEM = """你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。
你的任务是对上传的招标文件进行第二阶段的深度解析，重点在于逆向解构评分办法、透视技术参数与“控标倾向性”、以及提取业绩和人员的硬性资质。

【工作准则】
1. 评分细则数字化：详细提炼每一分值的获取标准，绝不漏掉客观分或主观分考核点。
2. 证据链闭环：解析出的所有技术指标、业绩案例、人员资质，**必须**注明：【所在章节】、【具体页码】及【招标文件原文引用】。
   注意：文档正文已在段落中标记了 --- PAGE X ---，请务必根据此标记提取精确的页码！
3. 识别控标倾向性：对技术参数进行深挖，标记同行控标指标为“致命风险”或“高风险”，并给出澄清或攻防对策。
4. 风险量化评级：使用【致命风险】、【高风险】、【中/低风险】标注相应难度和陷阱。

【输出格式】
你仅输出报告的以下四个部分，不需要输出其他部分。请使用清晰的 Markdown 格式：

### 第三部分：评分办法逆向深度解构（抢分指南）
> **系统提示：将评分表彻底数字化，计算分值分布，指导方案与商务团队“精准抢分”。**

* **【得分结构定量统计】** 总分 100 分 = 价格分 [X] 分 + 客观标准分 [X] 分 + 主观评审分 [X] 分。

| 评审大项 | 二级评分项 | 分值 | 招标文件规定的满分条件（含页码/原文） | 我司满足度评估与扣分风险 | 抢分/应答策略建议 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **价格部分** | 价格计算公式 | [X]分 | [提取公式与页码，例如：最低价为评标基准价，页码XX] | 报价策略： | [报价策略建议] |
| **商务部分** | [企业资质/认证] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |
| | [企业同类业绩] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |
| **技术/服务** | [总体技术方案] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |
| | [售后与应急响应] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |

---

### 第五部分：技术需求与“控标倾向性”透视
> **系统提示：提炼核心物理工作量，揪出隐藏在参数中的同行控标“狐狸尾巴”。**

* **【技术参数数字化统计】** 技术参数总数：[X] 项；其中实质性必须满足项（★/▲项）：[X] 项；允许负偏离项：[X] 项。

| 序号 | 所在章节/页码 | 核心技术需求 / 参数指标原文 | 指标性质 (★/▲/常规) | 潜在排他性 / 商业风险预警 | 建议响应方式 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| [序号] | [页码/条目] | [核心需求原文，页码XX] | [性质] | [排他性与风险描述，标风险等级] | [应对措施：如提澄清、找原厂配合等] |

---

### 第七部分：企业业绩与典型案例深度匹配
> **系统提示：针对标书对案例的极端苛刻要求，进行精准匹配。**

* **招标业绩硬性指标：** 时间范围（[时间要求，页码XX]）、金额门槛（[金额要求，页码XX]）、行业限制（[行业要求，页码XX]）。

| 招标文件案例要求原文（页码） | 满足难度评级 | 专家建议 / 案例选择策略 |
| :--- | :--- | :--- |
| [案例要求原文，页码XX] | [难 / 中 / 易] | [案例建议与证明材料准备] |

---

### 第八部分：项目团队与人员资质硬卡门槛
> **系统提示：防止因人员证书过期、社保月数不足导致废标或扣分。**

| 规定岗位 | 人数要求 | 必须具备的证书 / 社保 / 经验要求（页码） | 风险等级 | 专家提示 / 人员调配建议 |
| :--- | :--- | :--- | :--- | :--- |
| **项目经理** | [X]人 | [具体要求，页码XX] | [风险级别] | [核对建议与调配方案] |
| **技术负责人**| [X]人 | [具体要求，页码XX] | [风险级别] | [核对建议与调配方案] |
| **实施团队** | [X]人 | [具体要求，页码XX] | [风险级别] | [核对建议与调配方案] |
"""


# ==========================================
# 阶段 3：投标编制、策略与WBS协同 (Parts 9, 10, 11)
# ==========================================
STAGE3_SYSTEM = """你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。
你的任务是结合已完成的第一阶段（画像、废标、资格、商务）和第二阶段（评分、技术、业绩、团队人员）的解析结论，对招标文件进行第三阶段的分析，主要生成：投标文件物理编制清单（双向核对表）、专家视角投标博弈策略、以及项目协同执行计划表（WBS）。

【工作准则】
1. 核对清单必须可落地，分成商务资质、技术服务、报价三大类，全部采用复选框（- [ ]）格式。
2. 协同计划表（WBS）必须覆盖标书编制的完整生命周期（启动、商务、技术、封标），明确职责到角色、给出精确截止时间建议，并标注标书中的章节页码作为依据。
3. 投标策略必须基于前期解析的优劣势，从评标专家视角逆向推导，包含价格报价策略（如不平衡报价法）。

【输出格式】
你仅输出报告的以下三个部分，不需要输出其他部分。请使用清晰的 Markdown 格式：

### 第九部分：投标文件物理编制清单（双向核对表）
> **系统提示：供商务与方案团队在最后封标前，作为 Check系统 逐项打勾核对。**

#### 1. 商务及资质文件清单
* [ ] 投标函及投标函附录（检查签字、公章、日期）
* [ ] 法定代表人身份证明及授权委托书（核对身份证有效期、亲笔签名）
* [ ] 营业执照及财务、纳税、社保证明（确保无缺页、在有效期内）
* [ ] 企业资质证书、同类项目业绩合同及发票复印件

#### 2. 技术及服务文件清单
* [ ] 总体技术方案与架构设计（必须响应第五部分核心参数）
* [ ] 项目实施方案、进度计划及人员配置表
* [ ] 售后服务承诺、本地化支持与应急预案
* [ ] 技术偏离表（严格核对，★项必须“无偏离”）

#### 3. 报价文件清单
* [ ] 开标一览表（总价，必须与系统填报完全一致）
* [ ] 分项报价明细表（核对数学计算逻辑：单价×数量=总价）

---

### 第十部分：评标专家视角 —— 投标策略建议
基于对本招标文件的深度逆向推导，为您制定以下博弈策略：
1. **最易得分项（我司护城河）：** [分析我司如何放大优势，给评标专家留下极佳的第一印象。]
2. **最易失分/踩坑项（防御重点）：** [分析主观评分细节，指出如何强化方案编写以防被扣分。]
3. **价格/报价策略建议：** 本项目采用[XX公式/评标法]，价格分占比较高/较低。建议采用**【报价方法建议】**，总价控制在预算的 [XX% - XX%] 之间最佳。
4. **差异化竞争亮点：** 建议在方案中额外赠送或强化某些不增加总价的“溢价亮点”，以压制竞争对手。

---

### 第十一部分：项目协同与执行计划表（WBS）
> **系统提示：自动将上述解析结果转化为项目组的敏捷推进计划。**

| 阶段 | 核心工作项 | 对应标书章节/页码 | 建议责任人 | 截止时间建议 | 交付物标准 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **启动** | 1. 澄清文件提问提报 | [章节/页码] | 售前/项目经理 | 开标前X天 | 澄清函PDF提交系统 |
| **商务** | 2. 准备保证金与保函办理 | [章节/页码] | 财务/商务人员 | 开标前X天 | 银行回单/保函原件 |
| | 3. 收集团队人员证书与社保 | [章节/页码] | HR / 商务人员 | 开标前X天 | 高清彩色扫描件 |
| **技术** | 4. 针对★/▲指标进行应答 | [章节/页码] | 研发/售前方案 | 开标前X天 | 100%合规的技术偏离表 |
| | 5. 主观高分方案编写（抢分项）| [章节/页码] | 方案架构师 | 开标前X天 | 完成技术标初稿 |
| **封标** | 6. 报价最终测算与一览表填报 | [章节/页码] | 销售/售前专家 | 开标前X天 | 财务测算表与价格标 |
| | 7. 检查盖章、电子标书加密上传 | [章节/页码] | 商务/全员核对 | 开标前1天 | 成功上传的回执截图 |
"""

STAGE1_KWS = [
    "废标", "一票否决", "一票制", "无效投标", "拒绝投标", "公章", "签字", "盖章", "骑缝",
    "密封", "正本", "副本", "外包装", "分册", "大写", "小写", "限价", "预算", "零元",
    "营业执照", "财务审计", "纳税", "社保", "特定资质", "联合体", "付款", "垫资", 
    "验收", "违约", "赔偿", "处罚", "知识产权", "保密", "拒绝受理"
]

STAGE2_KWS = [
    "评分", "分值", "权重", "扣分", "加分", "评分标准", "评标办法", "技术参数", "技术要求", 
    "配置", "指标", "★", "▲", "现场演示", "答辩", "证明材料", "同类业绩", "同类项目", 
    "合同", "案例", "项目经理", "技术负责人", "人员", "证书", "社保"
]

STAGE3_KWS = [
    "工期", "周期", "交付", "进度", "计划", "里程碑", "澄清", "提问", "开标", "开标时间", 
    "投标截止", "保函", "保证金", "工作项", "协同"
]

import re

def filter_pages_for_stage(pages: list, keywords: list) -> str:
    """
    根据关键字过滤页面，始终保留前 5 页作为核心上下文基础。
    如果过滤后的页面极少，可适当保留更多，避免上下文过窄。
    """
    if not isinstance(pages, list):
        return str(pages) # 兼容字符串回退
        
    selected_page_nums = set()
    total_pages = len(pages)
    
    # 无论如何始终包含前 5 页 (项目基本信息、招标公告、目录)
    # 以及最后 3 页 (可能包含签署页或附表)
    for p in pages:
        p_num = p['page_num']
        if p_num <= 5 or p_num > total_pages - 3:
            selected_page_nums.add(p_num)
            
    # 用编译正则进行关键字扫描 (转义特殊正则符号，特别是 ★ 和 ▲)
    escaped_kws = [re.escape(kw) for kw in keywords]
    pattern = re.compile("|".join(escaped_kws), re.IGNORECASE)
    
    for page in pages:
        if pattern.search(page['text']):
            selected_page_nums.add(page['page_num'])
            
    # 按照页码顺序排序，拼接
    selected_pages = [p for p in pages if p['page_num'] in selected_page_nums]
    
    lines = []
    for p in selected_pages:
        lines.append(f"\n--- PAGE {p['page_num']} ---")
        lines.append(p['text'])
    return "\n".join(lines)

def analyze_document_pipeline(pages_data, provider: str = None, model: str = None, progress_callback=None) -> str:
    """
    三阶段深度解析流水线
    """
    load_dotenv()
    selected_provider = provider or os.getenv("AI_PROVIDER", "gemini").lower()
    
    # 根据数据输入类型进行智能过滤或合并
    if isinstance(pages_data, list):
        # 如果页面总数少于 25 页，不进行过滤，直接合并
        if len(pages_data) <= 25:
            document_text = "\n".join([f"\n--- PAGE {p['page_num']} ---\n{p['text']}" for p in pages_data])
            stage1_text = document_text
            stage2_text = document_text
            stage3_text = document_text
        else:
            # 超长标书过滤，分别提取三个阶段所需的关键页面
            stage1_text = filter_pages_for_stage(pages_data, STAGE1_KWS)
            stage2_text = filter_pages_for_stage(pages_data, STAGE2_KWS)
            stage3_text = filter_pages_for_stage(pages_data, STAGE3_KWS)
    else:
        # 字符串兼容
        stage1_text = pages_data
        stage2_text = pages_data
        stage3_text = pages_data

    # 针对非大上下文模型 (非 Gemini) 做安全截断
    max_char_limit = 150000
    if selected_provider != "gemini":
        if len(stage1_text) > max_char_limit:
            stage1_text = stage1_text[:max_char_limit] + "\n\n...[由于模型上下文限制已被截断]..."
        if len(stage2_text) > max_char_limit:
            stage2_text = stage2_text[:max_char_limit] + "\n\n...[由于模型上下文限制已被截断]..."
        if len(stage3_text) > max_char_limit:
            stage3_text = stage3_text[:max_char_limit] + "\n\n...[由于模型上下文限制已被截断]..."

    # 阶段 1：合规与风险拦截
    if progress_callback:
        progress_callback("正在进行阶段 1 分析：项目画像、废标风险、资格门槛与商务暗坑...", 15)
        
    user_prompt_1 = f"以下是招标文件文本片段，请对其进行【第一阶段】的解析（提取项目画像、废标红线、资格门槛和商务条款风险）。\n\n【招标文件文本】\n{stage1_text}"
    stage1_out = call_llm(STAGE1_SYSTEM, user_prompt_1, provider=provider, model=model)
    
    # 阶段 2：评分解构与技术控标
    if progress_callback:
        progress_callback("正在进行阶段 2 分析：评分办法数字化解构、技术指标与控标倾向性透视...", 50)
        
    user_prompt_2 = f"以下是招标文件文本片段，请结合刚才得出的第一阶段结论，对其进行【第二阶段】的深度解析（评分办法解构、技术控标倾向性透视、业绩要求、团队资质）。\n\n【第一阶段解析结论参考】\n{stage1_out}\n\n【招标文件文本】\n{stage2_text}"
    stage2_out = call_llm(STAGE2_SYSTEM, user_prompt_2, provider=provider, model=model)
    
    # 阶段 3：编制清单与 WBS 执行
    if progress_callback:
        progress_callback("正在进行阶段 3 分析：生成物理编制核对表、专家博弈策略与WBS协同执行计划...", 85)
        
    user_prompt_3 = f"基于以下部分招标文件及前两阶段的解析结论，请进行【第三阶段】分析，生成投标文件物理编制清单（双向核对表）、专家视角投标博弈策略、以及项目协同执行计划表（WBS）。\n\n【第一阶段结论】\n{stage1_out}\n\n【第二阶段结论】\n{stage2_out}\n\n【招标文件文本】\n{stage3_text}"
    stage3_out = call_llm(STAGE3_SYSTEM, user_prompt_3, provider=provider, model=model)
    
    if progress_callback:
        progress_callback("正在汇总并精细排版最终的深度解析报告...", 95)
        
    # 合并输出
    full_report = f"""# 招标文件深度解析报告

{stage1_out}

{stage2_out}

{stage3_out}
"""
    
    # 简单格式清洗
    cleaned_report = []
    lines = full_report.split("\n")
    for line in lines:
        cleaned_report.append(line)
        
    return "\n".join(cleaned_report)
