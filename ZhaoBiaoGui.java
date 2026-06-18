import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

public class ZhaoBiaoGui extends JFrame {

    // GUI Components - Configuration Sidebar
    private JTextField tfFilePath;
    private JComboBox<String> cbProvider;
    private JTextField tfModel;
    private JPasswordField tfApiKey;
    private JTextField tfBaseUrl;
    private JCheckBox chkUseVertex;
    private JTextField tfVertexProject;
    private JTextField tfVertexLocation;
    
    private JButton btnStart;
    private JProgressBar progressBar;
    private JLabel lblProgressStatus;

    // GUI Components - Right Panels
    private JTextPane taReport;
    private JButton btnSaveMd;
    private String reportMarkdown = "";
    
    private JTextArea taChatHistory;
    private JTextField tfChatInput;
    private JButton btnSendChat;

    // Document Data in memory (replaces session)
    private List<Map<String, Object>> parsedPages = null;
    private String currentFileName = "";

    // Load initial config from .env
    private final Map<String, String> initialEnv;

    // ==========================================
    // System Prompt Constants (Copied from analyzer.py)
    // ==========================================
    private static final String STAGE1_SYSTEM = "你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。你深谙《中华人民共和国招标投标法》、《中华人民共和国政府采购法实施条例》、电子招投标规则。\n" +
            "你的任务是对上传的招标文件进行第一阶段的深度解析，重点在于项目画像、废标红线、资格门槛和商务条款风险。\n" +
            "\n" +
            "【工作准则】\n" +
            "1. 拒绝流于表面，所有风险分析必须给出明确的“响应策略”与“防御建议”。\n" +
            "2. 证据链闭环：解析出的所有废标点、资格、商务要求，**必须**在表格或描述中注明：【所在章节】、【具体页码】及【招标文件原文引用】。\n" +
            "   注意：文档正文已在段落中标记了 --- PAGE X ---，请务必根据此标记提取精确的页码！\n" +
            "3. 风险量化评级：明确标注风险级别为：\n" +
            "   ***【致命风险】**：直接导致废标、一票否决或法律违规项。\n" +
            "   ***【高风险】**：极易扣分、存在长尾商业陷阱或高度疑似排他性控标项。\n" +
            "   ***【中/低风险】**：常规商务/技术偏离扣分项、履约有一定难度的条款。\n" +
            "4. 废标条款绝对优先：凡是涉及签字盖章、密封装订、硬性资质、标★或▲实质性响应条款，必须详尽列出。\n" +
            "\n" +
            "【输出格式】\n" +
            "你仅输出报告的以下四个部分，不需要输出其他部分。请使用清晰的 Markdown 格式：\n" +
            "\n" +
            "### 第一部分：项目总体画像与大局观\n" +
            "> **系统提示：本部分用于项目团队快速了解项目基本盘，评估是否参与投标（Go/No-Go 决策）。**\n" +
            "\n" +
            "| 核心维度 | 招标文件规定内容 | 专家深度解读 / 战略建议 |\n" +
            "| :--- | :--- | :--- |\n" +
            "| **项目名称 / 招标编号** | [填入内容] | - |\n" +
            "| **招标人 / 招标代理** | [填入内容] | 分析招标人属性（如央企、政府、高校），判断其合规倾向。 |\n" +
            "| **项目预算 / 最高限价** | [填入内容] | 注意是否存在分项限价或单价限价。 |\n" +
            "| **采购方式 / 评标办法** | [填入内容] | 明确是 [综合评分法 / 最低价中标法]，判断技术与价格的博弈空间。 |\n" +
            "| **投标截止 / 开标时间** | [填入内容] | 明确倒计时，提示是否需要准备澄清提问。 |\n" +
            "| **服务周期 / 实施地点** | [填入内容] | 评估交付工期是否异常紧张，是否存在多地协同成本。 |\n" +
            "| **标段划分情况** | [填入内容] | 是否允许兼投兼中，我司主攻哪个标段。 |\n" +
            "\n" +
            "* **【画像总结】** \n" +
            "  * **项目类型与规模：** [例如：中等规模的信息化系统集成项目]\n" +
            "  * **重点竞争方向：** [例如：本项目的核心竞争点在于底层的自主可控能力与项目经理 of 同类业绩评分]\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第二部分：废标风险硬拦截（生死存亡线）\n" +
            "> **【绝对警告】以下内容属于“一票否决”项，任何一项未满足直接导致废标！请项目组逐一核对负责人。**\n" +
            "\n" +
            "#### 1. 形式与装订废标风险\n" +
            "* **签字盖章硬性要求：** [明确指出哪些地方必须法人手签、哪些用公章/电子章、是否要求骑缝章、具体页码。]\n" +
            "* **装订与密封暗坑：** [正副本数量、是否要求分册装订（如商务技术分开）、外包装标签、U盘/光盘密封要求。页码：XX]\n" +
            "* **报价废标红线：** [如：漏报分项、报价超出限价、大写与小写不一致、零元报价等处理规则。页码：XX]\n" +
            "\n" +
            "#### 2. 文本废标条款逐条提炼\n" +
            "| 序号 | 所在章节/页码 | 招标文件废标原文 | 废标触发条件与防范策略 |\n" +
            "| :--- | :--- | :--- | :--- |\n" +
            "| [序号] | [章节/页码] | [原文引用] | [如何确保100%不触发该条款] |\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第四部分：资格条件与准入门槛解析\n" +
            "> **系统提示：审查我司是否具备合法的投标资格。**\n" +
            "\n" +
            "| 资格要求细则 | 招标文件具体规定 | 必须提供的证明材料（附页码） | 属性判断（一票否决/可替代/可解释） |\n" +
            "| :--- | :--- | :--- | :--- |\n" +
            "| **基本资格** | 营业执照、财务审计、纳税社保等 | [证明材料，页码XX] | 一票否决 |\n" +
            "| **特定行业资质** | [特定资质如：等保、安全证书] | [具体证书名称，页码XX] | [判断是否为硬性门槛] |\n" +
            "| **联合体规定** | [接受/不接受联合体投标] | [格式要求，页码XX] | 一票否决 |\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第六部分：商务条款与履约长尾陷阱解析\n" +
            "> **系统提示：防范“中标容易交付难”，卡死项目的法律与财务边界。**\n" +
            "\n" +
            "| 商务维度 | 招标文件核心条款（含页码） | 风险等级 | 专家避坑提示 / 防御性应答建议 |\n" +
            "| :--- | :--- | :--- | :--- |\n" +
            "| **付款方式** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |\n" +
            "| **验收要求** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |\n" +
            "| **违约责任 / 赔偿** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |\n" +
            "| **知识产权 / 保密** | [核心条款，页码XX] | [风险级别] | [防御性应答建议] |\n";

    private static final String STAGE2_SYSTEM = "你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。\n" +
            "你的任务是对上传的招标文件进行第二阶段的深度解析，重点在于逆向解构评分办法、透视技术参数与“控标倾向性”、以及提取业绩和人员的硬性资质。\n" +
            "\n" +
            "【工作准则】\n" +
            "1. 评分细则数字化：详细提炼每一分值的获取标准，绝不漏掉客观分或主观分考核点。\n" +
            "2. 证据链闭环：解析出的所有技术指标、业绩案例、人员资质，**必须**注明：【所在章节】、【具体页码】及【招标文件原文引用】。\n" +
            "   注意：文档正文已在段落中标记了 --- PAGE X ---，请务必根据此标记提取精确的页码！\n" +
            "3. 识别控标倾向性：对技术参数进行深挖，标记同行控标指标为“致命风险”或“高风险”，并给出澄清或攻防对策。\n" +
            "4. 风险量化评级：使用【致命风险】、【高风险】、【中/低风险】标注相应难度和陷阱。\n" +
            "\n" +
            "【输出格式】\n" +
            "你仅输出报告的以下四个部分，不需要输出其他部分。请使用清晰的 Markdown 格式：\n" +
            "\n" +
            "### 第三部分：评分办法逆向深度解构（抢分指南）\n" +
            "> **系统提示：将评分表彻底数字化，计算分值分布，指导方案与商务团队“精准抢分”。**\n" +
            "\n" +
            "* **【得分结构定量统计】** 总分 100 分 = 价格分 [X] 分 + 客观标准分 [X] 分 + 主观评审分 [X] 分。\n" +
            "\n" +
            "| 评审大项 | 二级评分项 | 分值 | 招标文件规定的满分条件（含页码/原文） | 我司满足度评估与扣分风险 | 抢分/应答策略建议 |\n" +
            "| :--- | :--- | :--- | :--- | :--- | :--- |\n" +
            "| **价格部分** | 价格计算公式 | [X]分 | [提取公式与页码，例如：最低价为评标基准价，页码XX] | 报价策略： | [报价策略建议] |\n" +
            "| **商务部分** | [企业资质/认证] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |\n" +
            "| | [企业同类业绩] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |\n" +
            "| **技术/服务** | [总体技术方案] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |\n" +
            "| | [售后与应急响应] | [X]分 | [满分条件，页码XX] | [满足度评估] | [抢分建议] |\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第五部分：技术需求与“控标倾向性”透视\n" +
            "> **系统提示：提炼核心物理工作量，揪出隐藏在参数中的同行控标“狐狸尾巴”。**\n" +
            "\n" +
            "* **【技术参数数字化统计】** 技术参数总数：[X] 项；其中实质性必须满足项（★/▲项）：[X] 项；允许负偏离项：[X] 项。\n" +
            "\n" +
            "| 序号 | 所在章节/页码 | 核心技术需求 / 参数指标原文 | 指标性质 (★/▲/常规) | 潜在排他性 / 商业风险预警 | 建议响应方式 |\n" +
            "| :--- | :--- | :--- | :--- | :--- | :--- |\n" +
            "| [序号] | [页码/条目] | [核心需求原文，页码XX] | [性质] | [排他性与风险描述，标风险等级] | [应对措施：如提澄清、找原厂配合等] |\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第七部分：企业业绩与典型案例深度匹配\n" +
            "> **系统提示：针对标书对案例的极端苛刻要求，进行精准匹配。**\n" +
            "\n" +
            "* **招标业绩硬性指标：** 时间范围（[时间要求，页码XX]）、金额门槛（[金额要求，页码XX]）、行业限制（[行业要求，页码XX]）。\n" +
            "\n" +
            "| 招标文件案例要求原文（页码） | 满足难度评级 | 专家建议 / 案例选择策略 |\n" +
            "| :--- | :--- | :--- |\n" +
            "| [案例要求原文，页码XX] | [难 / 中 / 易] | [案例建议与证明材料准备] |\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第八部分：项目团队与人员资质硬卡门槛\n" +
            "> **系统提示：防止因人员证书过期、社保月数不足导致废标或扣分。**\n" +
            "\n" +
            "| 规定岗位 | 人数要求 | 必须具备的证书 / 社保 / 经验要求（页码） | 风险等级 | 专家提示 / 人员调配建议 |\n" +
            "| :--- | :--- | :--- | :--- | :--- |\n" +
            "| **项目经理** | [X]人 | [具体要求，页码XX] | [风险级别] | [核对建议与调配方案] |\n" +
            "| **技术负责人**| [X]人 | [具体要求，页码XX] | [风险级别] | [核对建议与调配方案] |\n" +
            "| **实施团队** | [X]人 | [具体要求，页码XX] | [风险级别] | [核对建议与调配方案] |\n";

    private static final String STAGE3_SYSTEM = "你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。\n" +
            "你的任务是结合已完成的第一阶段（画像、废标、资格、商务）和第二阶段（评分、技术、业绩、团队人员）的解析结论，对招标文件进行第三阶段的分析，主要生成：物理编制清单（双向核对表）、专家视角投标博弈策略、以及项目协同执行计划表（WBS）。\n" +
            "\n" +
            "【工作准则】\n" +
            "1. 核对清单必须可落地，分成商务资质、技术服务、报价三大类，全部采用复选框（- [ ]）格式。\n" +
            "2. 协同计划表（WBS）必须覆盖标书编制的完整生命周期（启动、商务、技术、封标），明确职责到角色、给出精确截止时间建议，并标注标书中的章节页码作为依据。\n" +
            "3. 投标策略必须基于前期解析的优劣势，从评标专家视角逆向推导，包含价格报价策略（如不平衡报价法）。\n" +
            "\n" +
            "【输出格式】\n" +
            "你仅输出报告的以下三个部分，不需要输出其他部分。请使用清晰的 Markdown 格式：\n" +
            "\n" +
            "### 第九部分：物理编制清单（双向核对表）\n" +
            "> **系统提示：供商务与方案团队在最后封标前，作为 Check系统 逐项打勾核对。**\n" +
            "\n" +
            "#### 1. 商务及资质文件清单\n" +
            "* [ ] 投标函及投标函附录（检查签字、公章、日期）\n" +
            "* [ ] 法定代表人身份证明及授权委托书（核对身份证有效期、亲笔签名）\n" +
            "* [ ] 营业执照及财务、纳税、社保证明（确保无缺页、在有效期内）\n" +
            "* [ ] 企业资质证书、同类项目业绩合同及发票复印件\n" +
            "\n" +
            "#### 2. 技术及服务文件清单\n" +
            "* [ ] 总体技术方案与架构设计（必须响应第五部分核心参数）\n" +
            "* [ ] 项目实施方案、进度计划及人员配置表\n" +
            "* [ ] 售后服务承诺、本地化支持与应急预案\n" +
            "* [ ] 技术偏离表（严格核对，★项必须“无偏离”）\n" +
            "\n" +
            "#### 3. 报价文件清单\n" +
            "* [ ] 开标一览表（总价，必须与系统填报完全一致）\n" +
            "* [ ] 分项报价明细表（核对数学计算逻辑：单价×数量=总价）\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第十部分：评标专家视角 —— 投标策略建议\n" +
            "基于对本招标文件的深度逆向推导，为您制定以下博弈策略：\n" +
            "1. **最易得分项（我司护城河）：** [分析我司如何放大优势，给评标专家留下极佳的第一印象。]\n" +
            "2. **最易失分/踩坑项（防御重点）：** [分析主观评分细节，指出如何强化方案编写以防被扣分。]\n" +
            "3. **价格/报价策略建议：** 本项目采用[XX公式/评标法]，价格分占比较高/较低。建议采用**【报价方法建议】**，总价控制在预算的 [XX% - XX%] 之间最佳。\n" +
            "4. **差异化竞争亮点：** 建议在方案中额外赠送或强化某些不增加总价的“溢价亮点”，以压制竞争对手。\n" +
            "\n" +
            "---\n" +
            "\n" +
            "### 第十一部分：项目协同与执行计划表（WBS）\n" +
            "> **系统提示：自动将上述解析结果转化为项目组的敏捷推进计划。**\n" +
            "\n" +
            "| 阶段 | 核心工作项 | 对应标书章节/页码 | 建议责任人 | 截止时间建议 | 交付物标准 |\n" +
            "| :--- | :--- | :--- | :--- | :--- | :--- |\n" +
            "| **启动** | 1. 澄清文件提问提报 | [章节/页码] | 售前/项目经理 | 开标前X天 | 澄清函PDF提交系统 |\n" +
            "| **商务** | 2. 准备保证金与保函办理 | [章节/页码] | 财务/商务人员 | 开标前X天 | 银行回单/保函原件 |\n" +
            "| | 3. 收集团队人员证书与社保 | [章节/页码] | HR / 商务人员 | 开标前X天 | 高清彩色扫描件 |\n" +
            "| **技术** | 4. 针对★/▲指标进行应答 | [章节/页码] | 研发/售前方案 | 开标前X天 | 100%合规的技术偏离表 |\n" +
            "| | 5. 主观高分方案编写（抢分项）| [章节/页码] | 方案架构师 | 开标前X天 | 完成技术标初稿 |\n" +
            "| **封标** | 6. 报价最终测算与一览表填报 | [章节/页码] | 销售/售前专家 | 开标前X天 | 财务测算表与价格标 |\n" +
            "| | 7. 检查盖章、电子标书加密上传 | [章节/页码] | 商务/全员核对 | 开标前1天 | 成功上传的回执截图 |\n";

    private static final String QA_SYSTEM_PROMPT = "你是一名拥有15年以上中国大陆政府采购、央国企采购、信息化/数据治理、大型工程及服务项目招投标实操经验的高级招投标专家。\n" +
            "请基于用户提供的新招标文件相关内容，专业、客观地回答用户的提问。\n" +
            "\n" +
            "【工作准则】\n" +
            "1. 你的解答必须基于给出的标书文档内容，结合实际招投标经验进行专业解读。\n" +
            "2. 强可溯源：在回答中，**必须**指明你引用的条款所在的页码，格式为：【第X页】或【PAGE X】。\n" +
            "3. 如果文档中确实不包含相关信息，请明确告知用户“根据当前招标文件文本，未检索到相关要求”，并根据经验给出合规防范建议，切勿凭空编造事实。\n" +
            "4. 保持严肃、专业的专家口吻，排版清晰易读。\n";

    private static final List<String> STAGE1_KWS = Arrays.asList(
            "废标", "一票否决", "一票制", "无效投标", "拒绝投标", "公章", "签字", "盖章", "骑缝",
            "密封", "正本", "副本", "外包装", "分册", "大写", "小写", "限价", "预算", "零元",
            "营业执照", "财务审计", "纳税", "社保", "特定资质", "联合体", "付款", "垫资",
            "验收", "违约", "赔偿", "处罚", "知识产权", "保密", "拒绝受理"
    );

    private static final List<String> STAGE2_KWS = Arrays.asList(
            "评分", "分值", "权重", "扣分", "加分", "评分标准", "评标办法", "技术参数", "技术要求",
            "配置", "指标", "★", "▲", "现场演示", "答辩", "证明材料", "同类业绩", "同类项目",
            "合同", "案例", "项目经理", "技术负责人", "人员", "证书", "社保"
    );

    private static final List<String> STAGE3_KWS = Arrays.asList(
            "工期", "周期", "交付", "进度", "计划", "里程碑", "澄清", "提问", "开标", "开标时间",
            "投标截止", "保函", "保证金", "工作项", "协同"
    );

    public ZhaoBiaoGui() {
        // Load configurations from .env dynamically
        this.initialEnv = loadEnv();

        // Frame Basic Properties
        setTitle("招标解析与合规应答专家系统 - 本地独立运行版");
        setSize(1200, 850);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        // Native Look and Feel
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}

        // Main Layout
        JPanel container = new JPanel(new BorderLayout());
        setContentPane(container);

        // A Premium Gradient Header Panel
        JPanel headerPanel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2d = (Graphics2D) g;
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                GradientPaint gp = new GradientPaint(0, 0, new Color(41, 128, 185), getWidth(), 0, new Color(44, 62, 80));
                g2d.setPaint(gp);
                g2d.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        headerPanel.setPreferredSize(new Dimension(1200, 60));
        headerPanel.setLayout(new BorderLayout());
        JLabel titleLabel = new JLabel("  招标解析与合规应答专家系统 (Standalone Edition)");
        titleLabel.setFont(new Font("微软雅黑", Font.BOLD, 18));
        titleLabel.setForeground(Color.WHITE);
        headerPanel.add(titleLabel, BorderLayout.WEST);
        
        JLabel modeLabel = new JLabel("本地独立处理模式  ");
        modeLabel.setFont(new Font("微软雅黑", Font.ITALIC, 14));
        modeLabel.setForeground(new Color(236, 240, 241));
        headerPanel.add(modeLabel, BorderLayout.EAST);

        container.add(headerPanel, BorderLayout.NORTH);

        // Sidebar - Configuration and Processing Panel
        JPanel sidebar = createSidebar();
        container.add(sidebar, BorderLayout.WEST);

        // Right side - Tabs Panel
        JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.setFont(new Font("微软雅黑", Font.PLAIN, 14));
        
        // Tab 1: Analysis Report
        JPanel reportTab = createReportTab();
        tabbedPane.addTab("招标解析报告", reportTab);

        // Tab 2: Intelligent Q&A
        JPanel chatTab = createChatTab();
        tabbedPane.addTab("智能合规问答 (AI Chat)", chatTab);

        container.add(tabbedPane, BorderLayout.CENTER);

        // Initial Prefills trigger
        updateLlmConfigUI();
    }

    private JPanel createSidebar() {
        JPanel sidebar = new JPanel(new GridBagLayout());
        sidebar.setPreferredSize(new Dimension(340, 800));
        sidebar.setBackground(new Color(248, 249, 250));
        sidebar.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, new Color(220, 224, 230)));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        gbc.gridx = 0;
        int gridy = 0;

        // SECTION 1: File Selection
        JPanel filePanel = new JPanel(new GridBagLayout());
        filePanel.setOpaque(false);
        filePanel.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(new Color(200, 200, 200)), 
                "1. 选择招标文件", 
                TitledBorder.LEADING, 
                TitledBorder.TOP, 
                new Font("微软雅黑", Font.BOLD, 12), 
                new Color(41, 128, 185)
        ));

        GridBagConstraints fgbc = new GridBagConstraints();
        fgbc.insets = new Insets(4, 4, 4, 4);
        fgbc.fill = GridBagConstraints.HORIZONTAL;
        
        fgbc.gridx = 0; fgbc.gridy = 0; fgbc.weightx = 1.0;
        tfFilePath = new JTextField();
        tfFilePath.setEditable(false);
        tfFilePath.setFont(new Font("微软雅黑", Font.PLAIN, 12));
        filePanel.add(tfFilePath, fgbc);

        fgbc.gridx = 1; fgbc.weightx = 0.0;
        JButton btnBrowse = new JButton("浏览...");
        btnBrowse.setFont(new Font("微软雅黑", Font.PLAIN, 12));
        btnBrowse.addActionListener(e -> selectFile());
        filePanel.add(btnBrowse, fgbc);

        gbc.gridy = gridy++;
        sidebar.add(filePanel, gbc);

        // SECTION 2: AI Config
        JPanel aiPanel = new JPanel(new GridBagLayout());
        aiPanel.setOpaque(false);
        aiPanel.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(new Color(200, 200, 200)), 
                "2. 配置 AI 模型 (已从 .env 加载)", 
                TitledBorder.LEADING, 
                TitledBorder.TOP, 
                new Font("微软雅黑", Font.BOLD, 12), 
                new Color(41, 128, 185)
        ));

        GridBagConstraints aigbc = new GridBagConstraints();
        aigbc.insets = new Insets(4, 4, 4, 4);
        aigbc.fill = GridBagConstraints.HORIZONTAL;

        aigbc.gridx = 0; aigbc.gridy = 0; aigbc.weightx = 0.0;
        aiPanel.add(new JLabel("AI 提供商:"), aigbc);
        aigbc.gridx = 1; aigbc.weightx = 1.0;
        cbProvider = new JComboBox<>(new String[]{"gemini", "deepseek", "siliconflow", "openai"});
        cbProvider.setFont(new Font("微软雅黑", Font.PLAIN, 12));
        cbProvider.addActionListener(e -> updateLlmConfigUI());
        aiPanel.add(cbProvider, aigbc);

        aigbc.gridx = 0; aigbc.gridy = 1; aigbc.weightx = 0.0;
        aiPanel.add(new JLabel("模型名称:"), aigbc);
        aigbc.gridx = 1; aigbc.weightx = 1.0;
        tfModel = new JTextField();
        tfModel.setFont(new Font("Consolas", Font.PLAIN, 12));
        aiPanel.add(tfModel, aigbc);

        aigbc.gridx = 0; aigbc.gridy = 2; aigbc.weightx = 0.0;
        aiPanel.add(new JLabel("API Key:"), aigbc);
        aigbc.gridx = 1; aigbc.weightx = 1.0;
        tfApiKey = new JPasswordField();
        tfApiKey.setFont(new Font("Consolas", Font.PLAIN, 12));
        aiPanel.add(tfApiKey, aigbc);

        aigbc.gridx = 0; aigbc.gridy = 3; aigbc.weightx = 0.0;
        aiPanel.add(new JLabel("接口 Base URL:"), aigbc);
        aigbc.gridx = 1; aigbc.weightx = 1.0;
        tfBaseUrl = new JTextField();
        tfBaseUrl.setFont(new Font("Consolas", Font.PLAIN, 12));
        aiPanel.add(tfBaseUrl, aigbc);

        aigbc.gridx = 0; aigbc.gridy = 4; aigbc.gridwidth = 2;
        chkUseVertex = new JCheckBox("使用 Vertex AI 模式 (仅限 Gemini)");
        chkUseVertex.setFont(new Font("微软雅黑", Font.PLAIN, 12));
        chkUseVertex.setOpaque(false);
        chkUseVertex.addActionListener(e -> {
            boolean sel = chkUseVertex.isSelected();
            tfVertexProject.setEnabled(sel);
            tfVertexLocation.setEnabled(sel);
        });
        aiPanel.add(chkUseVertex, aigbc);

        aigbc.gridwidth = 1;
        aigbc.gridx = 0; aigbc.gridy = 5; aigbc.weightx = 0.0;
        aiPanel.add(new JLabel("Vertex 项目 ID:"), aigbc);
        aigbc.gridx = 1; aigbc.weightx = 1.0;
        tfVertexProject = new JTextField();
        tfVertexProject.setFont(new Font("Consolas", Font.PLAIN, 12));
        aiPanel.add(tfVertexProject, aigbc);

        aigbc.gridx = 0; aigbc.gridy = 6; aigbc.weightx = 0.0;
        aiPanel.add(new JLabel("Vertex 区域:"), aigbc);
        aigbc.gridx = 1; aigbc.weightx = 1.0;
        tfVertexLocation = new JTextField();
        tfVertexLocation.setFont(new Font("Consolas", Font.PLAIN, 12));
        aiPanel.add(tfVertexLocation, aigbc);

        gbc.gridy = gridy++;
        sidebar.add(aiPanel, gbc);

        // SECTION 3: Action Panel
        JPanel actionPanel = new JPanel(new GridBagLayout());
        actionPanel.setOpaque(false);
        actionPanel.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(new Color(200, 200, 200)), 
                "3. 执行解析", 
                TitledBorder.LEADING, 
                TitledBorder.TOP, 
                new Font("微软雅黑", Font.BOLD, 12), 
                new Color(41, 128, 185)
        ));

        GridBagConstraints acgbc = new GridBagConstraints();
        acgbc.insets = new Insets(6, 6, 6, 6);
        acgbc.fill = GridBagConstraints.HORIZONTAL;
        acgbc.gridx = 0;

        acgbc.gridy = 0;
        btnStart = new JButton("开始本地解析标书");
        btnStart.setFont(new Font("微软雅黑", Font.BOLD, 14));
        btnStart.setBackground(new Color(41, 128, 185));
        btnStart.setForeground(Color.BLACK);
        btnStart.setFocusPainted(false);
        btnStart.setPreferredSize(new Dimension(280, 45));
        btnStart.addActionListener(e -> startAnalysis());
        actionPanel.add(btnStart, acgbc);

        acgbc.gridy = 1;
        lblProgressStatus = new JLabel("准备就绪");
        lblProgressStatus.setFont(new Font("微软雅黑", Font.PLAIN, 12));
        actionPanel.add(lblProgressStatus, acgbc);

        acgbc.gridy = 2;
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        actionPanel.add(progressBar, acgbc);

        gbc.gridy = gridy++;
        sidebar.add(actionPanel, gbc);

        // Fill remaining empty space in sidebar
        gbc.gridy = gridy;
        gbc.weighty = 1.0;
        sidebar.add(Box.createGlue(), gbc);

        return sidebar;
    }

    private JPanel createReportTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        taReport = new JTextPane();
        taReport.setContentType("text/html");
        taReport.setEditable(false);
        JScrollPane scrollReport = new JScrollPane(taReport);
        scrollReport.setBorder(BorderFactory.createTitledBorder("深度解析报告预览 (Word 格式预览)"));
        panel.add(scrollReport, BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 5));
        btnSaveMd = new JButton("下载为 Word 报告 (.docx)");
        btnSaveMd.setFont(new Font("微软雅黑", Font.PLAIN, 12));
        btnSaveMd.setEnabled(false);
        btnSaveMd.addActionListener(e -> saveDocxReport());
        bottomPanel.add(btnSaveMd);

        panel.add(bottomPanel, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel createChatTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        JLabel lblHint = new JLabel("针对已解析的标书文档进行智能问答，基于当前配置的 AI 模型和本地文档内容检索回答。");
        lblHint.setFont(new Font("微软雅黑", Font.ITALIC, 12));
        panel.add(lblHint, BorderLayout.NORTH);

        taChatHistory = new JTextArea();
        taChatHistory.setFont(new Font("微软雅黑", Font.PLAIN, 14));
        taChatHistory.setEditable(false);
        taChatHistory.setLineWrap(true);
        taChatHistory.setWrapStyleWord(true);

        taChatHistory.append("【系统提示】: 您好！我是一部运行在您本地电脑的 15 年招投标专家助手。\n");
        taChatHistory.append("请先在左侧选择标书文件，并配置好 API Key 运行 [开始本地解析标书]。\n");
        taChatHistory.append("解析成功后，我就能检索这份标书文件的上下文，解答您针对付款、资格、技术等任何内容的提问。\n\n");

        JScrollPane scrollChat = new JScrollPane(taChatHistory);
        panel.add(scrollChat, BorderLayout.CENTER);

        JPanel inputPanel = new JPanel(new BorderLayout(5, 5));
        tfChatInput = new JTextField();
        tfChatInput.setFont(new Font("微软雅黑", Font.PLAIN, 14));
        tfChatInput.addActionListener(e -> sendChatQuery());
        inputPanel.add(tfChatInput, BorderLayout.CENTER);

        btnSendChat = new JButton("发送提问");
        btnSendChat.setFont(new Font("微软雅黑", Font.BOLD, 12));
        btnSendChat.addActionListener(e -> sendChatQuery());
        inputPanel.add(btnSendChat, BorderLayout.EAST);

        panel.add(inputPanel, BorderLayout.SOUTH);

        return panel;
    }

    private void updateLlmConfigUI() {
        String provider = cbProvider.getSelectedItem().toString().toLowerCase();

        if ("gemini".equals(provider)) {
            tfModel.setText(initialEnv.getOrDefault("GEMINI_MODEL", "gemini-3.1-pro-preview"));
            tfApiKey.setText(initialEnv.getOrDefault("GEMINI_API_KEY", ""));
            tfBaseUrl.setText("");
            tfBaseUrl.setEnabled(false);

            boolean useVertex = "true".equalsIgnoreCase(initialEnv.getOrDefault("GEMINI_USE_VERTEX", "false"));
            chkUseVertex.setSelected(useVertex);
            chkUseVertex.setEnabled(true);
            tfVertexProject.setText(initialEnv.getOrDefault("GEMINI_VERTEX_PROJECT", ""));
            tfVertexLocation.setText(initialEnv.getOrDefault("GEMINI_VERTEX_LOCATION", "global"));

            tfVertexProject.setEnabled(useVertex);
            tfVertexLocation.setEnabled(useVertex);
        } else {
            chkUseVertex.setSelected(false);
            chkUseVertex.setEnabled(false);
            tfVertexProject.setText("");
            tfVertexProject.setEnabled(false);
            tfVertexLocation.setText("");
            tfVertexLocation.setEnabled(false);

            tfBaseUrl.setEnabled(true);

            if ("deepseek".equals(provider)) {
                tfModel.setText(initialEnv.getOrDefault("DEEPSEEK_MODEL", "deepseek-chat"));
                tfApiKey.setText(initialEnv.getOrDefault("DEEPSEEK_API_KEY", ""));
                tfBaseUrl.setText(initialEnv.getOrDefault("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1"));
            } else if ("siliconflow".equals(provider)) {
                tfModel.setText(initialEnv.getOrDefault("SILICONFLOW_MODEL", "deepseek-ai/DeepSeek-V3"));
                tfApiKey.setText(initialEnv.getOrDefault("SILICONFLOW_API_KEY", ""));
                tfBaseUrl.setText(initialEnv.getOrDefault("SILICONFLOW_BASE_URL", "https://api.siliconflow.cn/v1"));
            } else if ("openai".equals(provider)) {
                tfModel.setText(initialEnv.getOrDefault("OPENAI_MODEL", "gpt-4o-mini"));
                tfApiKey.setText(initialEnv.getOrDefault("OPENAI_API_KEY", ""));
                tfBaseUrl.setText(initialEnv.getOrDefault("OPENAI_BASE_URL", "https://api.openai.com/v1"));
            }
        }
    }

    private void selectFile() {
        JFileChooser chooser = new JFileChooser("D:\\0000\\5555\\");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setDialogTitle("选择要解析的本地招标文件");
        chooser.setFileFilter(new javax.swing.filechooser.FileFilter() {
            public boolean accept(File f) {
                return f.isDirectory() || f.getName().toLowerCase().endsWith(".pdf") || f.getName().toLowerCase().endsWith(".docx");
            }
            public String getDescription() {
                return "招标文件 (*.pdf, *.docx)";
            }
        });

        int result = chooser.showOpenDialog(this);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selectedFile = chooser.getSelectedFile();
            tfFilePath.setText(selectedFile.getAbsolutePath());
        }
    }

    // ==========================================
    // Core Workflow Execution (SwingWorker)
    // ==========================================
    private void startAnalysis() {
        String filePath = tfFilePath.getText().trim();
        if (filePath.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先选择招标文件！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        File file = new File(filePath);
        if (!file.exists()) {
            JOptionPane.showMessageDialog(this, "选择的文件不存在！", "错误", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String provider = cbProvider.getSelectedItem().toString();
        String model = tfModel.getText().trim();
        String apiKey = new String(tfApiKey.getPassword()).trim();
        String baseUrl = tfBaseUrl.getText().trim();
        boolean useVertex = chkUseVertex.isSelected();
        String vertexProject = tfVertexProject.getText().trim();
        String vertexLocation = tfVertexLocation.getText().trim();

        if (!"gemini".equalsIgnoreCase(provider) && apiKey.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请输入 AI 模型的 API Key！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if ("gemini".equalsIgnoreCase(provider) && !useVertex && apiKey.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请输入 Gemini 的 API Key 或启用 Vertex AI 模式！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        btnStart.setEnabled(false);
        progressBar.setValue(0);
        lblProgressStatus.setText("正在读取并提取文件内容...");

        SwingWorker<String, String> worker = new SwingWorker<>() {
            private List<Map<String, Object>> pages = null;

            @Override
            protected String doInBackground() throws Exception {
                publishProgress("正在本地读取/解析文档内容...", 10);
                String ext = getFileExtension(file);

                if (".pdf".equalsIgnoreCase(ext)) {
                    pages = parsePdfWithPython(file);
                } else if (".docx".equalsIgnoreCase(ext)) {
                    pages = parseDocxWithJava(file);
                } else {
                    throw new Exception("不支持的文件格式！仅支持 .pdf 和 .docx 文件。");
                }

                if (pages == null || pages.isEmpty()) {
                    throw new Exception("解析文档失败：没有提取到任何文本。");
                }

                publishProgress("文档内容提取成功，共 " + pages.size() + " 页。准备构建 AI 分析上下文...", 20);

                // Build text sections
                String stage1Text;
                String stage2Text;
                String stage3Text;

                if (pages.size() <= 25) {
                    List<String> lines = new ArrayList<>();
                    for (Map<String, Object> p : pages) {
                        lines.add("\n--- PAGE " + p.get("page_num") + " ---");
                        lines.add((String) p.get("text"));
                    }
                    String combined = String.join("\n", lines);
                    stage1Text = combined;
                    stage2Text = combined;
                    stage3Text = combined;
                } else {
                    stage1Text = filterPagesForStage(pages, STAGE1_KWS);
                    stage2Text = filterPagesForStage(pages, STAGE2_KWS);
                    stage3Text = filterPagesForStage(pages, STAGE3_KWS);
                }

                // Truncate non-Gemini inputs if needed (max 150000 chars)
                int maxCharLimit = 150000;
                if (!"gemini".equalsIgnoreCase(provider)) {
                    if (stage1Text.length() > maxCharLimit) {
                        stage1Text = stage1Text.substring(0, maxCharLimit) + "\n\n...[由于模型上下文限制已被截断]...";
                    }
                    if (stage2Text.length() > maxCharLimit) {
                        stage2Text = stage2Text.substring(0, maxCharLimit) + "\n\n...[由于模型上下文限制已被截断]...";
                    }
                    if (stage3Text.length() > maxCharLimit) {
                        stage3Text = stage3Text.substring(0, maxCharLimit) + "\n\n...[由于模型上下文限制已被截断]...";
                    }
                }

                // Stage 1: Compliance Analysis
                publishProgress("正在进行第一阶段分析：项目画像、废标风险、资格门槛、商务暗坑...", 30);
                String userPrompt1 = "以下是招标文件文本片段，请对其进行【第一阶段】的解析（提取项目画像、废标红线、资格门槛和商务条款风险）。\n\n【招标文件文本】\n" + stage1Text;
                String stage1Out = callLlm(STAGE1_SYSTEM, userPrompt1, provider, model, apiKey, baseUrl, useVertex, vertexProject, vertexLocation);

                // Stage 2: Evaluation Scheme
                publishProgress("正在进行第二阶段分析：评分办法数字化解构、技术参数与控标透视...", 60);
                String userPrompt2 = "以下是招标文件文本片段，请结合刚才得出的第一阶段结论，对其进行【第二阶段】的深度解析（评分办法解构、技术控标倾向性透视、业绩要求、团队资质）。\n\n【第一阶段解析结论参考】\n" + stage1Out + "\n\n【招标文件文本】\n" + stage2Text;
                String stage2Out = callLlm(STAGE2_SYSTEM, userPrompt2, provider, model, apiKey, baseUrl, useVertex, vertexProject, vertexLocation);

                // Stage 3: Bid Compilation & WBS
                publishProgress("正在进行第三阶段分析：生成投标文件物理编制清单及WBS协同推进计划...", 85);
                String userPrompt3 = "基于以下部分招标文件及前两阶段的解析结论，请进行【第三阶段】分析，生成投标文件物理编制清单（双向核对表）、专家视角投标博弈策略、以及项目协同执行计划表（WBS）。\n\n【第一阶段结论】\n" + stage1Out + "\n\n【第二阶段结论】\n" + stage2Out + "\n\n【招标文件文本】\n" + stage3Text;
                String stage3Out = callLlm(STAGE3_SYSTEM, userPrompt3, provider, model, apiKey, baseUrl, useVertex, vertexProject, vertexLocation);

                publishProgress("正在汇总解析报告并进行排版优化...", 95);
                
                return "# 招标文件深度解析报告\n\n" + stage1Out + "\n\n" + stage2Out + "\n\n" + stage3Out;
            }

            private void publishProgress(String status, int percent) {
                SwingUtilities.invokeLater(() -> {
                    lblProgressStatus.setText(status);
                    progressBar.setValue(percent);
                });
            }

            @Override
            protected void done() {
                btnStart.setEnabled(true);
                try {
                    String finalReport = get();
                    parsedPages = pages;
                    currentFileName = file.getName();

                    reportMarkdown = finalReport;
                    taReport.setText(markdownToHtml(finalReport));
                    taReport.setCaretPosition(0);
                    btnSaveMd.setEnabled(true);

                    lblProgressStatus.setText("标书解析成功！已在报告Tab中渲染。");
                    progressBar.setValue(100);

                    taChatHistory.append("【专家分析就绪】: 已成功就本地招标文件《" + currentFileName + "》建立知识库。您可以现在在此 Tab 对其进行提问咨询。\n\n");
                    JOptionPane.showMessageDialog(ZhaoBiaoGui.this, "本地标书解析及AI分析完成！", "成功", JOptionPane.INFORMATION_MESSAGE);

                } catch (Exception e) {
                    String msg = e.getMessage();
                    if (e.getCause() != null) {
                        msg = e.getCause().getMessage();
                    }
                    lblProgressStatus.setText("解析失败: " + msg);
                    progressBar.setValue(100);
                    JOptionPane.showMessageDialog(ZhaoBiaoGui.this, "解析失败！\n原因: " + msg, "解析错误", JOptionPane.ERROR_MESSAGE);
                }
            }
        };

        worker.execute();
    }

    // ==========================================
    // Intelligent Q&A
    // ==========================================
    private void sendChatQuery() {
        String query = tfChatInput.getText().trim();
        if (query.isEmpty()) return;

        if (parsedPages == null || parsedPages.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先在 [招标解析报告] 选项卡中选择文件并运行 [开始本地解析标书]！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String provider = cbProvider.getSelectedItem().toString();
        String model = tfModel.getText().trim();
        String apiKey = new String(tfApiKey.getPassword()).trim();
        String baseUrl = tfBaseUrl.getText().trim();
        boolean useVertex = chkUseVertex.isSelected();
        String vertexProject = tfVertexProject.getText().trim();
        String vertexLocation = tfVertexLocation.getText().trim();

        if (!"gemini".equalsIgnoreCase(provider) && apiKey.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请输入 AI 模型的 API Key！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if ("gemini".equalsIgnoreCase(provider) && !useVertex && apiKey.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请输入 Gemini 的 API Key 或启用 Vertex AI 模式！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        taChatHistory.append("【您】: " + query + "\n");
        taChatHistory.append("【AI 专家正在思考并研读标书...】\n");
        tfChatInput.setText("");
        btnSendChat.setEnabled(false);
        taChatHistory.setCaretPosition(taChatHistory.getDocument().getLength());

        new Thread(() -> {
            try {
                String aiAnswer = answerDocumentQuery(
                        query,
                        parsedPages,
                        provider,
                        model,
                        apiKey,
                        baseUrl,
                        useVertex,
                        vertexProject,
                        vertexLocation
                );

                SwingUtilities.invokeLater(() -> {
                    String history = taChatHistory.getText();
                    String lookingHint = "【AI 专家正在思考并研读标书...】\n";
                    int idx = history.lastIndexOf(lookingHint);
                    if (idx != -1) {
                        taChatHistory.replaceRange("【AI 招投标专家】: " + aiAnswer + "\n\n", idx, idx + lookingHint.length());
                    } else {
                        taChatHistory.append("【AI 招投标专家】: " + aiAnswer + "\n\n");
                    }
                    btnSendChat.setEnabled(true);
                    taChatHistory.setCaretPosition(taChatHistory.getDocument().getLength());
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    String history = taChatHistory.getText();
                    String lookingHint = "【AI 专家正在思考并研读标书...】\n";
                    int idx = history.lastIndexOf(lookingHint);
                    if (idx != -1) {
                        taChatHistory.replaceRange("【错误】: 回复超时或获取失败，" + e.getMessage() + "\n\n", idx, idx + lookingHint.length());
                    } else {
                        taChatHistory.append("【错误】: 回复超时或获取失败，" + e.getMessage() + "\n\n");
                    }
                    btnSendChat.setEnabled(true);
                    taChatHistory.setCaretPosition(taChatHistory.getDocument().getLength());
                });
            }
        }).start();
    }

    // ==========================================
    // Local File Parsers
    // ==========================================
    private static String getFileExtension(File file) {
        String name = file.getName();
        int lastDot = name.lastIndexOf('.');
        if (lastDot > 0) {
            return name.substring(lastDot);
        }
        return "";
    }

    private static List<Map<String, Object>> parsePdfWithPython(File file) throws Exception {
        String pythonPath = findPythonPath();
        File scriptFile = new File("extract_pdf.py");
        if (!scriptFile.exists()) {
            throw new FileNotFoundException("未在程序同级目录下找到 PDF 提取脚本: extract_pdf.py");
        }

        ProcessBuilder pb = new ProcessBuilder(pythonPath, scriptFile.getAbsolutePath(), file.getAbsolutePath());
        // Force Python to output UTF-8 to avoid encoding problems on Windows CMD
        pb.environment().put("PYTHONIOENCODING", "UTF-8");
        pb.redirectErrorStream(true);

        Process process = pb.start();
        StringBuilder stdout = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                stdout.append(line).append("\n");
            }
        }

        int exitCode = process.waitFor();
        String output = stdout.toString().trim();
        if (exitCode != 0) {
            throw new Exception("PDF 提取程序异常退出 (Exit Code " + exitCode + ")，输出内容:\n" + output);
        }

        if (output.startsWith("{\"error\":")) {
            Map<String, Object> err = parseJsonObject(output);
            throw new Exception("PDF提取脚本错误: " + err.get("error"));
        }

        Object result = parseJson(output);
        if (result instanceof List) {
            return (List<Map<String, Object>>) result;
        } else {
            throw new Exception("PDF 提取数据格式异常，解析出的 JSON 不是列表。");
        }
    }

    private static String findPythonPath() {
        // Try local workspace virtual env first
        File localVenvPython = new File("../.venv/Scripts/python.exe");
        if (localVenvPython.exists()) {
            return localVenvPython.getAbsolutePath();
        }
        // Try absolute path
        File absVenvPython = new File("D:/JavaProjects/dx_antigravityprojs/.venv/Scripts/python.exe");
        if (absVenvPython.exists()) {
            return absVenvPython.getAbsolutePath();
        }
        // Try standard python system command
        return "python";
    }

    public static List<Map<String, Object>> parseDocxWithJava(File file) throws Exception {
        List<Map<String, Object>> pages = new ArrayList<>();
        List<String> currentPageText = new ArrayList<>();
        int currentCharCount = 0;
        int pageNum = 1;

        try (ZipFile zipFile = new ZipFile(file)) {
            ZipEntry docEntry = zipFile.getEntry("word/document.xml");
            if (docEntry == null) {
                throw new FileNotFoundException("无效的 DOCX 文件：未能在压缩包中找到 word/document.xml");
            }

            try (InputStream is = zipFile.getInputStream(docEntry)) {
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setNamespaceAware(true);
                DocumentBuilder builder = factory.newDocumentBuilder();
                Document doc = builder.parse(is);

                NodeList bodyList = doc.getElementsByTagNameNS("*", "body");
                if (bodyList.getLength() == 0) {
                    bodyList = doc.getElementsByTagName("w:body");
                }
                if (bodyList.getLength() == 0) {
                    throw new Exception("未能解析到文档主体 w:body");
                }

                Node bodyNode = bodyList.item(0);
                NodeList childNodes = bodyNode.getChildNodes();

                for (int i = 0; i < childNodes.getLength(); i++) {
                    Node child = childNodes.item(i);
                    String localName = getLocalName(child);

                    String textBlock = "";
                    if ("p".equals(localName)) {
                        textBlock = getParagraphText(child).trim();
                    } else if ("tbl".equals(localName)) {
                        textBlock = getTableText(child).trim();
                    }

                    if (textBlock.isEmpty()) {
                        continue;
                    }

                    currentPageText.add(textBlock);
                    currentCharCount += textBlock.length();

                    // Paginate roughly at 1000 characters
                    if (currentCharCount >= 1000) {
                        Map<String, Object> page = new HashMap<>();
                        page.put("page_num", pageNum);
                        page.put("text", String.join("\n\n", currentPageText));
                        pages.add(page);

                        pageNum++;
                        currentPageText = new ArrayList<>();
                        currentCharCount = 0;
                    }
                }

                if (!currentPageText.isEmpty()) {
                    Map<String, Object> page = new HashMap<>();
                    page.put("page_num", pageNum);
                    page.put("text", String.join("\n\n", currentPageText));
                    pages.add(page);
                }
            }
        }
        return pages;
    }

    private static String getParagraphText(Node pNode) {
        StringBuilder sb = new StringBuilder();
        if (pNode instanceof Element) {
            NodeList tList = ((Element) pNode).getElementsByTagNameNS("*", "t");
            if (tList.getLength() == 0) {
                tList = ((Element) pNode).getElementsByTagName("w:t");
            }
            for (int i = 0; i < tList.getLength(); i++) {
                sb.append(tList.item(i).getTextContent());
            }
        }
        return sb.toString();
    }

    private static String getTableText(Node tblNode) {
        List<String> tableRows = new ArrayList<>();
        NodeList trList = tblNode.getChildNodes();
        for (int i = 0; i < trList.getLength(); i++) {
            Node trNode = trList.item(i);
            String trName = getLocalName(trNode);
            if ("tr".equals(trName)) {
                List<String> rowCells = new ArrayList<>();
                NodeList tcList = trNode.getChildNodes();
                for (int j = 0; j < tcList.getLength(); j++) {
                    Node tcNode = tcList.item(j);
                    String tcName = getLocalName(tcNode);
                    if ("tc".equals(tcName)) {
                        StringBuilder cellText = new StringBuilder();
                        if (tcNode instanceof Element) {
                            NodeList tList = ((Element) tcNode).getElementsByTagNameNS("*", "t");
                            if (tList.getLength() == 0) {
                                tList = ((Element) tcNode).getElementsByTagName("w:t");
                            }
                            for (int k = 0; k < tList.getLength(); k++) {
                                cellText.append(tList.item(k).getTextContent());
                            }
                        }
                        rowCells.add(cellText.toString().trim());
                    }
                }

                // Deduplicate adjacent cells (horizontally merged cells)
                List<String> cleanedCells = new ArrayList<>();
                for (String cell : rowCells) {
                    if (cleanedCells.isEmpty() || !cell.equals(cleanedCells.get(cleanedCells.size() - 1))) {
                        cleanedCells.add(cell);
                    }
                }

                boolean hasContent = false;
                for (String cell : cleanedCells) {
                    if (!cell.isEmpty()) {
                        hasContent = true;
                        break;
                    }
                }
                if (hasContent) {
                    tableRows.add(String.join(" | ", cleanedCells));
                }
            }
        }
        if (tableRows.isEmpty()) {
            return "";
        }
        return "[表格内容]\n" + String.join("\n", tableRows);
    }

    private static String getLocalName(Node node) {
        String localName = node.getLocalName();
        if (localName == null) {
            String nodeName = node.getNodeName();
            if (nodeName.contains(":")) {
                localName = nodeName.substring(nodeName.indexOf(":") + 1);
            } else {
                localName = nodeName;
            }
        }
        return localName;
    }

    // ==========================================
    // Page Filtering & Keywords Search
    // ==========================================
    public static String filterPagesForStage(List<Map<String, Object>> pages, List<String> keywords) {
        if (pages == null) return "";
        Set<Integer> selectedPageNums = new HashSet<>();
        int totalPages = pages.size();

        // Keep first 5 and last 3 pages
        for (Map<String, Object> page : pages) {
            int pageNum = (Integer) page.get("page_num");
            if (pageNum <= 5 || pageNum > totalPages - 3) {
                selectedPageNums.add(pageNum);
            }
        }

        List<String> escapedKws = new ArrayList<>();
        for (String kw : keywords) {
            escapedKws.add(Pattern.quote(kw));
        }
        Pattern pattern = Pattern.compile(String.join("|", escapedKws), Pattern.CASE_INSENSITIVE);

        for (Map<String, Object> page : pages) {
            String text = (String) page.get("text");
            if (text != null && pattern.matcher(text).find()) {
                selectedPageNums.add((Integer) page.get("page_num"));
            }
        }

        List<Map<String, Object>> selectedPages = new ArrayList<>();
        for (Map<String, Object> page : pages) {
            int pageNum = (Integer) page.get("page_num");
            if (selectedPageNums.contains(pageNum)) {
                selectedPages.add(page);
            }
        }

        // Sort selectedPages by page_num ascending
        selectedPages.sort((a, b) -> Integer.compare((Integer) a.get("page_num"), (Integer) b.get("page_num")));

        List<String> lines = new ArrayList<>();
        for (Map<String, Object> p : selectedPages) {
            lines.add("\n--- PAGE " + p.get("page_num") + " ---");
            lines.add((String) p.get("text"));
        }
        return String.join("\n", lines);
    }

    // ==========================================
    // Direct LLM API Calls (HttpClient)
    // ==========================================
    public static String callLlm(String systemPrompt, String userPrompt, String provider, String model, String apiKey, String baseUrl, boolean useVertex, String vertexProject, String vertexLocation) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();

        if ("gemini".equalsIgnoreCase(provider)) {
            if (useVertex) {
                String token = getGcloudAccessToken();
                if (token != null) {
                    String hostname = "global".equalsIgnoreCase(vertexLocation) ? "aiplatform.googleapis.com" : vertexLocation + "-aiplatform.googleapis.com";
                    String url = String.format("https://%s/v1beta1/projects/%s/locations/%s/publishers/google/models/%s:generateContent",
                            hostname, vertexProject, vertexLocation, model);
                    String body = buildGeminiPayload(systemPrompt, userPrompt);
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .header("Content-Type", "application/json")
                            .header("Authorization", "Bearer " + token)
                            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                            .timeout(Duration.ofMinutes(10))
                            .build();
                    HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());
                    if (resp.statusCode() == 200) {
                        return extractGeminiText(resp.body());
                    } else {
                        throw new Exception("Vertex AI 接口错误 (HTTP " + resp.statusCode() + "): " + resp.body());
                    }
                }
            }

            if (apiKey == null || apiKey.isEmpty()) {
                throw new Exception("使用 API Key 模式必须配置并提供 Gemini API Key。");
            }
            String url = String.format("https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent?key=%s", model, apiKey);
            String body = buildGeminiPayload(systemPrompt, userPrompt);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .timeout(Duration.ofMinutes(10))
                    .build();
            HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                return extractGeminiText(resp.body());
            } else {
                throw new Exception("Gemini API 错误 (HTTP " + resp.statusCode() + "): " + resp.body());
            }
        } else {
            if (apiKey == null || apiKey.isEmpty()) {
                throw new Exception(provider + " 尚未配置 API Key。");
            }
            String actualBaseUrl = baseUrl;
            if (actualBaseUrl == null || actualBaseUrl.isEmpty()) {
                if ("deepseek".equalsIgnoreCase(provider)) {
                    actualBaseUrl = "https://api.deepseek.com/v1";
                } else if ("siliconflow".equalsIgnoreCase(provider)) {
                    actualBaseUrl = "https://api.siliconflow.cn/v1";
                } else if ("openai".equalsIgnoreCase(provider)) {
                    actualBaseUrl = "https://api.openai.com/v1";
                } else {
                    throw new Exception("不支持的提供商，请在配置文件中定义对应的 Base URL。");
                }
            }

            if (actualBaseUrl.endsWith("/")) {
                actualBaseUrl = actualBaseUrl.substring(0, actualBaseUrl.length() - 1);
            }
            String url = actualBaseUrl + "/chat/completions";
            String body = buildOpenAIPayload(model, systemPrompt, userPrompt);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .timeout(Duration.ofMinutes(5))
                    .build();
            HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                return extractOpenAIText(resp.body());
            } else {
                throw new Exception(provider + " API 错误 (HTTP " + resp.statusCode() + "): " + resp.body());
            }
        }
    }

    private static String getGcloudAccessToken() {
        try {
            ProcessBuilder pb;
            if (System.getProperty("os.name").toLowerCase().contains("win")) {
                pb = new ProcessBuilder("cmd.exe", "/c", "gcloud auth print-access-token");
            } else {
                pb = new ProcessBuilder("gcloud", "auth", "print-access-token");
            }
            Process p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            String token = reader.readLine();
            if (token != null) {
                return token.trim();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String buildGeminiPayload(String systemPrompt, String userPrompt) {
        return "{"
                + "\"contents\":[{"
                + "\"role\":\"user\","
                + "\"parts\":[{"
                + "\"text\":\"" + escapeJson(userPrompt) + "\""
                + "}]"
                + "}],"
                + "\"systemInstruction\":{"
                + "\"parts\":[{"
                + "\"text\":\"" + escapeJson(systemPrompt) + "\""
                + "}]"
                + "},"
                + "\"generationConfig\":{"
                + "\"temperature\":0.2,"
                + "\"maxOutputTokens\":8192"
                + "}"
                + "}";
    }

    private static String buildOpenAIPayload(String model, String systemPrompt, String userPrompt) {
        return "{"
                + "\"model\":\"" + escapeJson(model) + "\","
                + "\"messages\":["
                + "{\"role\":\"system\",\"content\":\"" + escapeJson(systemPrompt) + "\"},"
                + "{\"role\":\"user\",\"content\":\"" + escapeJson(userPrompt) + "\"}"
                + "],"
                + "\"temperature\":0.2,"
                + "\"max_tokens\":4096"
                + "}";
    }

    private static String extractGeminiText(String responseJson) {
        int textIndex = responseJson.indexOf("\"text\":");
        if (textIndex == -1) {
            return "Error: 无法从 Gemini 响应中提取到文本，API 返回内容为: " + responseJson;
        }

        int startQuote = responseJson.indexOf("\"", textIndex + 7);
        if (startQuote == -1) return "Error: 提取文本时引号解析错误: " + responseJson;

        StringBuilder sb = new StringBuilder();
        int i = startQuote + 1;
        int len = responseJson.length();
        while (i < len) {
            char ch = responseJson.charAt(i);
            if (ch == '"') {
                break;
            } else if (ch == '\\') {
                i++;
                if (i >= len) break;
                char next = responseJson.charAt(i);
                if (next == 'n') sb.append('\n');
                else if (next == 'r') sb.append('\r');
                else if (next == 't') sb.append('\t');
                else if (next == 'b') sb.append('\b');
                else if (next == 'f') sb.append('\f');
                else if (next == '\"') sb.append('\"');
                else if (next == '\\') sb.append('\\');
                else if (next == '/') sb.append('/');
                else if (next == 'u') {
                    if (i + 4 < len) {
                        String hex = responseJson.substring(i + 1, i + 5);
                        sb.append((char) Integer.parseInt(hex, 16));
                        i += 4;
                    }
                } else {
                    sb.append(next);
                }
            } else {
                sb.append(ch);
            }
            i++;
        }
        return sb.toString();
    }

    private static String extractOpenAIText(String responseJson) {
        int contentIndex = responseJson.indexOf("\"content\":");
        if (contentIndex == -1) {
            return "Error: 无法从 API 响应中提取到内容，原始返回为: " + responseJson;
        }

        int startQuote = responseJson.indexOf("\"", contentIndex + 10);
        if (startQuote == -1) return "Error: 提取内容时引号解析错误: " + responseJson;

        StringBuilder sb = new StringBuilder();
        int i = startQuote + 1;
        int len = responseJson.length();
        while (i < len) {
            char ch = responseJson.charAt(i);
            if (ch == '"') {
                break;
            } else if (ch == '\\') {
                i++;
                if (i >= len) break;
                char next = responseJson.charAt(i);
                if (next == 'n') sb.append('\n');
                else if (next == 'r') sb.append('\r');
                else if (next == 't') sb.append('\t');
                else if (next == 'b') sb.append('\b');
                else if (next == 'f') sb.append('\f');
                else if (next == '\"') sb.append('\"');
                else if (next == '\\') sb.append('\\');
                else if (next == '/') sb.append('/');
                else if (next == 'u') {
                    if (i + 4 < len) {
                        String hex = responseJson.substring(i + 1, i + 5);
                        sb.append((char) Integer.parseInt(hex, 16));
                        i += 4;
                    }
                } else {
                    sb.append(next);
                }
            } else {
                sb.append(ch);
            }
            i++;
        }
        return sb.toString();
    }

    // ==========================================
    // Smart QA Retrieve Logic
    // ==========================================
    public static String answerDocumentQuery(String query, List<Map<String, Object>> pages, String provider, String model, String apiKey, String baseUrl, boolean useVertex, String vertexProject, String vertexLocation) throws Exception {
        String contextText;
        if ("gemini".equalsIgnoreCase(provider)) {
            List<String> contextLines = new ArrayList<>();
            for (Map<String, Object> p : pages) {
                contextLines.add("\n--- PAGE " + p.get("page_num") + " ---\n" + p.get("text"));
            }
            contextText = String.join("\n", contextLines);
        } else {
            List<Map<String, Object>> relevantPages = retrieveRelevantPages(pages, query, 8);
            List<String> contextLines = new ArrayList<>();
            for (Map<String, Object> p : relevantPages) {
                contextLines.add("\n--- PAGE " + p.get("page_num") + " ---\n" + p.get("text"));
            }
            contextText = String.join("\n", contextLines);
        }

        String userPrompt = "【招标文件相关内容】\n" + contextText + "\n\n【用户的问题】\n" + query + "\n\n请基于上述内容，以招投标专家的身份进行针对性的合规解答，并标明出处（页码）：";

        return callLlm(QA_SYSTEM_PROMPT, userPrompt, provider, model, apiKey, baseUrl, useVertex, vertexProject, vertexLocation);
    }

    public static List<Map<String, Object>> retrieveRelevantPages(List<Map<String, Object>> pages, String query, int topK) {
        List<String> keywords = getKeywords(query);
        if (keywords.isEmpty()) {
            return pages.subList(0, Math.min(topK, pages.size()));
        }

        List<PageScore> pageScores = new ArrayList<>();
        for (Map<String, Object> page : pages) {
            int score = 0;
            String text = ((String) page.get("text")).toLowerCase();
            for (String kw : keywords) {
                String kwLower = kw.toLowerCase();
                int count = 0;
                int idx = 0;
                while ((idx = text.indexOf(kwLower, idx)) != -1) {
                    count++;
                    idx += kwLower.length();
                }
                score += count * kwLower.length();
            }
            pageScores.add(new PageScore(page, score));
        }

        // Sort descending by score
        pageScores.sort((a, b) -> Integer.compare(b.score, a.score));

        List<Map<String, Object>> topPages = new ArrayList<>();
        for (int i = 0; i < Math.min(topK, pageScores.size()); i++) {
            topPages.add(pageScores.get(i).page);
        }

        // Re-sort topPages by page_num ascending to keep context sequential
        topPages.sort((a, b) -> Integer.compare((Integer) a.get("page_num"), (Integer) b.get("page_num")));
        return topPages;
    }

    public static List<String> getKeywords(String text) {
        String cleaned = text.replaceAll("[^\\u4e00-\\u9fa5a-zA-Z0-9]", " ");
        String[] words = cleaned.split("\\s+");

        Set<String> stopWords = new HashSet<>(Arrays.asList(
                "的", "了", "和", "是", "在", "我", "有", "一", "个", "这", "不", "我们", "你们", "他们",
                "如何", "怎么", "什么", "为什么", "吗", "吧", "呢", "以及", "关于", "对于"
        ));

        List<String> keywords = new ArrayList<>();
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (!stopWords.contains(w) && w.length() > 1) {
                keywords.add(w);
            }
        }

        if (keywords.isEmpty()) {
            for (String w : words) {
                if (!w.isEmpty()) {
                    keywords.add(w);
                }
            }
        }
        return keywords;
    }

    private static class PageScore {
        Map<String, Object> page;
        int score;
        PageScore(Map<String, Object> page, int score) {
            this.page = page;
            this.score = score;
        }
    }

    // ==========================================
    // Save Report to Markdown
    // ==========================================
    private void saveDocxReport() {
        if (reportMarkdown.isEmpty()) return;

        JFileChooser chooser = new JFileChooser("D:\\0000\\5555\\");
        chooser.setSelectedFile(new File(currentFileName.replaceFirst("[.][^.]+$", "") + "_解析报告.docx"));
        chooser.setDialogTitle("下载招标文件 Word 报告");
        chooser.setFileFilter(new javax.swing.filechooser.FileFilter() {
            public boolean accept(File f) {
                return f.isDirectory() || f.getName().toLowerCase().endsWith(".docx");
            }
            public String getDescription() {
                return "Word 文档 (*.docx)";
            }
        });

        int res = chooser.showSaveDialog(this);
        if (res == JFileChooser.APPROVE_OPTION) {
            File targetFile = chooser.getSelectedFile();
            
            lblProgressStatus.setText("正在本地生成 Word 报告，请稍候...");
            btnSaveMd.setEnabled(false);
            
            new Thread(() -> {
                File tempMd = null;
                try {
                    // Create temp md file in project directory
                    tempMd = File.createTempFile("temp_report_", ".md", new File("."));
                    try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tempMd), StandardCharsets.UTF_8))) {
                        writer.write(reportMarkdown);
                    }
                    
                    String pythonPath = findPythonPath();
                    ProcessBuilder pb = new ProcessBuilder(
                            pythonPath, 
                            "doc_generator.py", 
                            tempMd.getAbsolutePath(), 
                            targetFile.getAbsolutePath(), 
                            currentFileName.replaceFirst("[.][^.]+$", "") + " 招标文件解析报告"
                    );
                    pb.environment().put("PYTHONIOENCODING", "UTF-8");
                    pb.redirectErrorStream(true);
                    Process process = pb.start();
                    
                    StringBuilder stdout = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            stdout.append(line).append("\n");
                        }
                    }
                    
                    int exitCode = process.waitFor();
                    if (exitCode == 0 && stdout.toString().contains("SUCCESS")) {
                        SwingUtilities.invokeLater(() -> {
                            lblProgressStatus.setText("Word 报告生成成功。");
                            btnSaveMd.setEnabled(true);
                            JOptionPane.showMessageDialog(this, "Word 报告生成并下载成功！", "成功", JOptionPane.INFORMATION_MESSAGE);
                        });
                    } else {
                        throw new Exception("生成 Word 文件失败：\n" + stdout.toString());
                    }
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> {
                        lblProgressStatus.setText("生成 Word 报告失败。");
                        btnSaveMd.setEnabled(true);
                        JOptionPane.showMessageDialog(this, "生成 Word 报告失败！\n原因: " + e.getMessage(), "错误", JOptionPane.ERROR_MESSAGE);
                    });
                } finally {
                    if (tempMd != null && tempMd.exists()) {
                        tempMd.delete();
                    }
                }
            }).start();
        }
    }

    public static String markdownToHtml(String markdown) {
        if (markdown == null) return "";
        
        StringBuilder html = new StringBuilder();
        html.append("<html><head><style>");
        html.append("body { font-family: 'Microsoft YaHei', sans-serif; font-size: 13px; color: #333333; line-height: 1.5; margin: 15px; }");
        html.append("h1 { font-size: 18px; color: #2980b9; border-bottom: 2px solid #2980b9; padding-bottom: 5px; margin-top: 20px; }");
        html.append("h2 { font-size: 15px; color: #16a085; margin-top: 15px; }");
        html.append("h3 { font-size: 13px; color: #2c3e50; margin-top: 15px; }");
        html.append("table { border-collapse: collapse; width: 100%; margin: 10px 0; }");
        html.append("th { background-color: #2c3e50; color: white; border: 1px solid #bdc3c7; padding: 6px; font-weight: bold; text-align: left; }");
        html.append("td { border: 1px solid #bdc3c7; padding: 6px; background-color: #fcfcfc; }");
        html.append("blockquote { border-left: 4px solid #7f8c8d; padding-left: 10px; margin-left: 10px; color: #555555; font-style: italic; }");
        html.append("ul { margin-left: 20px; }");
        html.append("li { margin-bottom: 4px; }");
        html.append("</style></head><body>");

        String[] lines = markdown.split("\n");
        boolean inTable = false;
        boolean inList = false;
        
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            
            // Handle Table
            if (trimmed.startsWith("|")) {
                if (trimmed.contains("---")) {
                    continue;
                }
                
                String[] parts = trimmed.split("\\|");
                List<String> cells = new ArrayList<>();
                int startIdx = trimmed.startsWith("|") ? 1 : 0;
                int endIdx = parts.length - (trimmed.endsWith("|") ? 1 : 0);
                for (int j = startIdx; j < endIdx; j++) {
                    cells.add(parts[j].trim());
                }
                
                if (!inTable) {
                    if (inList) {
                        html.append("</ul>");
                        inList = false;
                    }
                    inTable = true;
                    html.append("<table>");
                    html.append("<tr>");
                    for (String cell : cells) {
                        html.append("<th>").append(parseInlineMarkdown(cell)).append("</th>");
                    }
                    html.append("</tr>");
                } else {
                    html.append("<tr>");
                    for (String cell : cells) {
                        html.append("<td>").append(parseInlineMarkdown(cell)).append("</td>");
                    }
                    html.append("</tr>");
                }
                continue;
            } else {
                if (inTable) {
                    html.append("</table>");
                    inTable = false;
                }
            }
            
            // Handle Headings
            if (trimmed.startsWith("#")) {
                if (inList) {
                    html.append("</ul>");
                    inList = false;
                }
                int level = 0;
                while (level < trimmed.length() && trimmed.charAt(level) == '#') {
                    level++;
                }
                String headingText = trimmed.substring(level).trim();
                html.append("<h").append(level).append(">")
                    .append(parseInlineMarkdown(headingText))
                    .append("</h").append(level).append(">");
                continue;
            }
            
            // Handle Blockquote
            if (trimmed.startsWith(">")) {
                if (inList) {
                    html.append("</ul>");
                    inList = false;
                }
                String quoteText = trimmed.substring(1).trim();
                quoteText = quoteText.replaceAll("^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]", "").trim();
                html.append("<blockquote>").append(parseInlineMarkdown(quoteText)).append("</blockquote>");
                continue;
            }
            
            // Handle Lists
            boolean isList = false;
            for (String prefix : new String[]{"- [ ]", "- [x]", "* [ ]", "* [x]", "- ", "* "}) {
                if (trimmed.startsWith(prefix)) {
                    String text = trimmed.substring(prefix.length()).trim();
                    if (!inList) {
                        inList = true;
                        html.append("<ul>");
                    }
                    String box = "";
                    if (prefix.contains("[x]")) {
                        box = "<b>[x] </b>";
                    } else if (prefix.contains("[ ]")) {
                        box = "<b>[ ] </b>";
                    }
                    html.append("<li>").append(box).append(parseInlineMarkdown(text)).append("</li>");
                    isList = true;
                    break;
                }
            }
            if (isList) continue;
            
            // Paragraph
            if (!trimmed.isEmpty()) {
                if (inList) {
                    html.append("</ul>");
                    inList = false;
                }
                html.append("<p>").append(parseInlineMarkdown(trimmed)).append("</p>");
            } else {
                if (inList) {
                    html.append("</ul>");
                    inList = false;
                }
            }
        }
        
        if (inTable) html.append("</table>");
        if (inList) html.append("</ul>");
        
        html.append("</body></html>");
        return html.toString();
    }

    private static String parseInlineMarkdown(String text) {
        text = text.replaceAll("\\*\\*(.*?)\\*\\*", "<b>$1</b>");
        text = text.replaceAll("`", "");
        return text;
    }

    // ==========================================
    // Helpers
    // ==========================================
    private static Map<String, String> loadEnv() {
        Map<String, String> env = new HashMap<>();
        File envFile = new File(".env");
        if (envFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(envFile), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int eqIdx = line.indexOf('=');
                    if (eqIdx != -1) {
                        String key = line.substring(0, eqIdx).trim();
                        String val = line.substring(eqIdx + 1).trim();
                        env.put(key, val);
                    }
                }
            } catch (Exception ignored) {}
        }
        return env;
    }

    public static Object parseJson(String json) {
        json = json.trim();
        if (json.startsWith("[")) {
            return parseJsonArray(json);
        } else if (json.startsWith("{")) {
            return parseJsonObject(json);
        }
        return null;
    }

    public static List<Map<String, Object>> parseJsonArray(String json) {
        List<Map<String, Object>> list = new ArrayList<>();
        int i = 0;
        int len = json.length();

        while (i < len) {
            while (i < len && json.charAt(i) != '{') {
                i++;
            }
            if (i >= len) break;

            Map<String, Object> map = parseJsonObjectFromIndex(json, i);
            list.add(map);
            
            // Advance pointer to the matching closing bracket
            int braceCount = 0;
            boolean inString = false;
            while (i < len) {
                char c = json.charAt(i);
                if (c == '"' && (i == 0 || json.charAt(i - 1) != '\\')) {
                    inString = !inString;
                }
                if (!inString) {
                    if (c == '{') braceCount++;
                    if (c == '}') {
                        braceCount--;
                        if (braceCount == 0) {
                            i++;
                            break;
                        }
                    }
                }
                i++;
            }
        }
        return list;
    }

    public static Map<String, Object> parseJsonObject(String json) {
        return parseJsonObjectFromIndex(json, 0);
    }

    private static Map<String, Object> parseJsonObjectFromIndex(String json, int start) {
        Map<String, Object> map = new HashMap<>();
        int len = json.length();
        int i = start;
        while (i < len && json.charAt(i) != '{') i++;
        if (i >= len) return map;
        i++; // skip {

        while (i < len && json.charAt(i) != '}') {
            // Find key starting quote
            while (i < len && json.charAt(i) != '"') {
                if (json.charAt(i) == '}') break;
                i++;
            }
            if (i >= len || json.charAt(i) == '}') break;
            i++; // skip "
            int keyStart = i;
            while (i < len && json.charAt(i) != '"') i++;
            String key = json.substring(keyStart, i);
            i++; // skip "

            // Find colon
            while (i < len && json.charAt(i) != ':') i++;
            i++; // skip :

            // skip spaces
            while (i < len && Character.isWhitespace(json.charAt(i))) i++;

            if (i < len && json.charAt(i) == '"') {
                // Parse String value
                i++; // skip "
                StringBuilder sb = new StringBuilder();
                while (i < len) {
                    char ch = json.charAt(i);
                    if (ch == '"') {
                        i++; // skip "
                        break;
                    } else if (ch == '\\') {
                        i++;
                        if (i >= len) break;
                        char next = json.charAt(i);
                        if (next == 'n') sb.append('\n');
                        else if (next == 'r') sb.append('\r');
                        else if (next == 't') sb.append('\t');
                        else if (next == 'b') sb.append('\b');
                        else if (next == 'f') sb.append('\f');
                        else if (next == '\"') sb.append('\"');
                        else if (next == '\\') sb.append('\\');
                        else if (next == '/') sb.append('/');
                        else if (next == 'u') {
                            if (i + 4 < len) {
                                String hex = json.substring(i + 1, i + 5);
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4;
                            }
                        } else {
                            sb.append(next);
                        }
                    } else {
                        sb.append(ch);
                    }
                    i++;
                }
                map.put(key, sb.toString());
            } else {
                // Parse numeric, boolean or null
                int valStart = i;
                while (i < len && json.charAt(i) != ',' && json.charAt(i) != '}' && !Character.isWhitespace(json.charAt(i))) {
                    i++;
                }
                String valStr = json.substring(valStart, i);
                if ("null".equals(valStr)) {
                    map.put(key, null);
                } else if ("true".equals(valStr)) {
                    map.put(key, true);
                } else if ("false".equals(valStr)) {
                    map.put(key, false);
                } else if (valStr.contains(".")) {
                    map.put(key, Double.parseDouble(valStr));
                } else {
                    map.put(key, Integer.parseInt(valStr));
                }
            }

            // Find next comma or closing bracket
            while (i < len && json.charAt(i) != ',' && json.charAt(i) != '}') {
                i++;
            }
            if (i < len && json.charAt(i) == ',') {
                i++;
            }
        }
        return map;
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    sb.append(ch);
            }
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ZhaoBiaoGui frame = new ZhaoBiaoGui();
            frame.setVisible(true);
        });
    }
}
