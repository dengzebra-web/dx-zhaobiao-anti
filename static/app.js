/* ==========================================================================
   招标解析与合规应答专家系统 - Frontend Logic (Vanilla JS)
   ========================================================================== */

let currentSessionId = "";
let currentReportMd = "";
let currentFileName = "";
let pageCount = 0;

// 缓存解析出的交互式数据结构，便于增删改后重新拼接 Markdown
let checklistItems = [];
let wbsItems = [];

// DOM 元素引用
const el = {
    providerSelect: document.getElementById("ai-provider"),
    modelInput: document.getElementById("ai-model"),
    dropzone: document.getElementById("dropzone"),
    fileInput: document.getElementById("file-input"),
    fileInfoBox: document.getElementById("selected-file-info"),
    fileNameText: document.getElementById("selected-file-name"),
    btnCancelFile: document.getElementById("btn-cancel-file"),
    btnStartAnalyze: document.getElementById("btn-start-analyze"),
    historyList: document.getElementById("history-list"),
    loadingOverlay: document.getElementById("loading-overlay"),
    loadingStatus: document.getElementById("loading-status"),
    progressBar: document.getElementById("progress-bar"),
    progressPercent: document.getElementById("progress-percent"),
    welcomeState: document.getElementById("welcome-state"),
    reportContainer: document.getElementById("report-container"),
    reportDocTitle: document.getElementById("report-doc-title"),
    metaUploadTime: document.getElementById("meta-upload-time"),
    metaPageCount: document.getElementById("meta-page-count"),
    btnExportMarkdown: document.getElementById("btn-export-markdown"),
    btnExportDocx: document.getElementById("btn-export-docx"),
    tabBtns: document.querySelectorAll(".tab-btn"),
    tabPanes: document.querySelectorAll(".tab-pane"),
    chatSidebar: document.getElementById("chat-sidebar"),
    chatMessages: document.getElementById("chat-messages"),
    chatForm: document.getElementById("chat-form"),
    chatInput: document.getElementById("chat-input"),
    btnChatSend: document.getElementById("btn-chat-send")
};

// 默认模型映射
const defaultModels = {
    gemini: "gemini-3.1-pro-preview",
    deepseek: "deepseek-chat",
    siliconflow: "deepseek-ai/DeepSeek-V3"
};

// 初始化事件监听
document.addEventListener("DOMContentLoaded", () => {
    initModelConfig();
    initUploadEvents();
    initTabEvents();
    initChatEvents();
    loadHistoryList();
});

// 1. 模型提供商与默认模型切换
function initModelConfig() {
    el.providerSelect.addEventListener("change", () => {
        const val = el.providerSelect.value;
        if (defaultModels[val]) {
            el.modelInput.value = defaultModels[val];
        }
    });
}

// 2. 文件上传与拖拽逻辑
let selectedFile = null;

function initUploadEvents() {
    // 拖拽事件
    ["dragenter", "dragover"].forEach(eventName => {
        el.dropzone.addEventListener(eventName, (e) => {
            e.preventDefault();
            el.dropzone.classList.add("dragover");
        }, false);
    });

    ["dragleave", "drop"].forEach(eventName => {
        el.dropzone.addEventListener(eventName, (e) => {
            e.preventDefault();
            el.dropzone.classList.remove("dragover");
        }, false);
    });

    el.dropzone.addEventListener("drop", (e) => {
        const dt = e.dataTransfer;
        const files = dt.files;
        if (files.length > 0) {
            handleFileSelect(files[0]);
        }
    });

    // 点击浏览文件
    el.dropzone.addEventListener("click", () => {
        el.fileInput.click();
    });

    el.fileInput.addEventListener("change", () => {
        if (el.fileInput.files.length > 0) {
            handleFileSelect(el.fileInput.files[0]);
        }
    });

    // 取消选择文件
    el.btnCancelFile.addEventListener("click", (e) => {
        e.stopPropagation(); // 阻止触发 dropzone 的点击事件
        resetFileSelection();
    });

    // 点击开始解析
    el.btnStartAnalyze.addEventListener("click", () => {
        if (selectedFile) {
            uploadAndAnalyze(selectedFile);
        }
    });
}

function handleFileSelect(file) {
    const ext = file.name.split('.').pop().toLowerCase();
    if (ext !== "pdf" && ext !== "docx") {
        alert("不支持的文件格式！请上传 PDF 或 DOCX 文件。");
        return;
    }
    selectedFile = file;
    el.fileNameText.textContent = `${file.name} (${(file.size / 1024 / 1024).toFixed(2)} MB)`;
    el.fileInfoBox.style.display = "flex";
    el.dropzone.style.display = "none";
    el.btnStartAnalyze.disabled = false;
}

function resetFileSelection() {
    selectedFile = null;
    el.fileInput.value = "";
    el.fileInfoBox.style.display = "none";
    el.dropzone.style.display = "flex";
    el.btnStartAnalyze.disabled = true;
}

// 3. 上传与解析 API 联动
async function uploadAndAnalyze(file) {
    try {
        showLoading("文件上传并提取文本中...", 5);
        
        // A. 上传文件获取 session_id
        const formData = new FormData();
        formData.append("file", file);
        
        const uploadResponse = await fetch("/api/upload", {
            method: "POST",
            body: formData
        });
        
        if (!uploadResponse.ok) {
            const err = await uploadResponse.json();
            throw new Error(err.detail || "上传失败");
        }
        
        const uploadResult = await uploadResponse.json();
        const sessionId = uploadResult.session_id;
        currentFileName = uploadResult.file_name;
        pageCount = uploadResult.page_count;
        
        // B. 触发解析
        showLoading("已提取文本，正发送给 AI 进行级联解析...", 15);
        const analyzeResponse = await fetch("/api/analyze", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                session_id: sessionId,
                provider: el.providerSelect.value,
                model: el.modelInput.value
            })
        });
        
        if (!analyzeResponse.ok) {
            const err = await analyzeResponse.json();
            throw new Error(err.detail || "提交解析失败");
        }
        
        // C. 开始轮询进度
        pollProgress(sessionId);
        
    } catch (e) {
        hideLoading();
        alert(`解析失败: ${e.message}`);
        resetFileSelection();
    }
}

function showLoading(statusText, percentage) {
    el.loadingOverlay.style.display = "flex";
    el.loadingStatus.textContent = statusText;
    el.progressBar.style.width = `${percentage}%`;
    el.progressPercent.textContent = `${percentage}%`;
}

function hideLoading() {
    el.loadingOverlay.style.display = "none";
}

function pollProgress(sessionId) {
    const interval = setInterval(async () => {
        try {
            const response = await fetch(`/api/progress/${sessionId}`);
            if (!response.ok) return;
            const progress = await response.json();
            
            showLoading(progress.status, progress.percent);
            
            if (progress.error) {
                clearInterval(interval);
                hideLoading();
                alert(`解析出错: ${progress.error}`);
                resetFileSelection();
            } else if (progress.percent === 100 && progress.status === "解析完成") {
                clearInterval(interval);
                hideLoading();
                loadReport(sessionId);
                resetFileSelection();
            }
        } catch (e) {
            console.error("轮询错误:", e);
        }
    }, 2000);
}

// 4. 加载并展示分析报告
async function loadReport(sessionId) {
    try {
        const response = await fetch(`/api/report/${sessionId}`);
        if (!response.ok) {
            throw new Error("加载报告失败");
        }
        const data = await response.json();
        
        currentSessionId = sessionId;
        currentReportMd = data.report_md;
        currentFileName = data.file_name;
        pageCount = data.page_count;
        
        // 更新 UI
        el.welcomeState.style.display = "none";
        el.reportContainer.style.display = "flex";
        el.chatSidebar.style.display = "flex";
        
        el.reportDocTitle.textContent = currentFileName.replace(/\.[^/.]+$/, "") + " - 标书深度解析报告";
        el.metaPageCount.innerHTML = `<i class="fa-regular fa-file"></i> 总页数: ${pageCount} 页`;
        
        const uploadTime = new Date(data.uploaded_at).toLocaleString();
        el.metaUploadTime.innerHTML = `<i class="fa-regular fa-clock"></i> 上传时间: ${uploadTime}`;
        
        // 渲染完整报告
        renderReport();
        
        // 重置聊天
        resetChatMessages();
        
        // 刷新历史列表
        loadHistoryList();
        
    } catch (e) {
        alert(e.message);
    }
}

// 5. 渲染各 Tabs 内容
function renderReport() {
    // 渲染“完整报告”Tab
    el.reportContainer.querySelector("#markdown-full-content").innerHTML = marked.parse(currentReportMd);
    
    // 解析并提取出 11 个子部分
    for (let i = 1; i <= 11; i++) {
        // 第 9 部分 (编制清单) 和第 11 部分 (WBS) 单独走交互式逻辑
        if (i === 9) {
            parseAndRenderChecklist();
            continue;
        }
        if (i === 11) {
            parseAndRenderWBS();
            continue;
        }
        
        const sectionContent = extractSection(currentReportMd, i);
        const contentTab = document.getElementById(`content-tab-${i}`);
        if (contentTab) {
            if (sectionContent) {
                contentTab.innerHTML = marked.parse(sectionContent);
            } else {
                contentTab.innerHTML = `<p style="color: var(--text-muted); text-align: center; padding: 40px 0;">该项在报告中不存在或提取失败</p>`;
            }
        }
    }
}

// 提取指定部分的内容 (正则 + 逻辑扫描)
function extractSection(markdown, sectionNum) {
    const markers = {
        1: "第一部分", 2: "第二部分", 3: "第三部分", 4: "第四部分",
        5: "第五部分", 6: "第六部分", 7: "第七部分", 8: "第八部分",
        9: "第九部分", 10: "第十部分", 11: "第十一部分"
    };
    
    const targetMarker = markers[sectionNum];
    if (!targetMarker) return "";
    
    const lines = markdown.split("\n");
    let inSection = false;
    let sectionLines = [];
    
    for (let i = 0; i < lines.length; i++) {
        const line = lines[i];
        const trimmed = line.trim();
        
        // 匹配标题，如 "### 第一部分："
        if (trimmed.startsWith("### ") && trimmed.includes(targetMarker)) {
            inSection = true;
            sectionLines.push(line);
            continue;
        }
        
        if (inSection) {
            // 如果遇到其他主章节标题，终止提取
            if (trimmed.startsWith("### ") || trimmed.startsWith("## ") || trimmed.startsWith("# ")) {
                let isNextSection = false;
                for (let num in markers) {
                    if (trimmed.includes(markers[num]) && markers[num] !== targetMarker) {
                        isNextSection = true;
                        break;
                    }
                }
                if (isNextSection) {
                    break;
                }
            }
            sectionLines.push(line);
        }
    }
    
    return sectionLines.join("\n").trim();
}

// 6. 交互式 Tabs 切换
function initTabEvents() {
    el.tabBtns.forEach(btn => {
        btn.addEventListener("click", () => {
            // 清除旧的 active
            el.tabBtns.forEach(b => b.classList.remove("active"));
            el.tabPanes.forEach(p => p.classList.remove("active"));
            
            // 设置新的 active
            btn.classList.add("active");
            const tabId = btn.getAttribute("data-tab");
            
            if (tabId === "tab-all") {
                document.getElementById("tab-all").classList.add("active");
            } else {
                const sectionNum = tabId.split("-")[1];
                document.getElementById(`tab-${sectionNum}`).classList.add("active");
            }
        });
    });
}

// ==========================================================================
// 任务 9：解析与渲染交互式核对清单 (Checklist)
// ==========================================================================
function parseAndRenderChecklist() {
    const sectionContent = extractSection(currentReportMd, 9);
    checklistItems = []; // 清空
    
    if (!sectionContent) return;
    
    const lines = sectionContent.split("\n");
    let currentCategory = ""; // 'business', 'technical', 'pricing'
    
    lines.forEach(line => {
        const trimmed = line.trim();
        
        // 判定分类
        if (trimmed.includes("商务及资质文件")) {
            currentCategory = "business";
        } else if (trimmed.includes("技术及服务文件")) {
            currentCategory = "technical";
        } else if (trimmed.includes("报价文件")) {
            currentCategory = "pricing";
        }
        
        // 匹配复选框行 `- [ ] 标题` 或 `- [x] 标题`
        const match = trimmed.match(/^[-*]\s*\[([ xX])\]\s*(.+)$/);
        if (match && currentCategory) {
            const isChecked = match[1].toLowerCase() === 'x';
            const text = match[2].trim();
            checklistItems.push({
                text: text,
                checked: isChecked,
                category: currentCategory
            });
        }
    });
    
    renderChecklistUI();
}

function renderChecklistUI() {
    const categories = {
        business: document.getElementById("chk-group-business"),
        technical: document.getElementById("chk-group-technical"),
        pricing: document.getElementById("chk-group-pricing")
    };
    
    // 清空列表
    Object.values(categories).forEach(el => el.innerHTML = "");
    
    checklistItems.forEach((item, index) => {
        const container = categories[item.category];
        if (!container) return;
        
        const chkItem = document.createElement("div");
        chkItem.className = `checklist-item ${item.checked ? 'checked' : ''}`;
        
        chkItem.innerHTML = `
            <input type="checkbox" ${item.checked ? 'checked' : ''}>
            <span>${item.text}</span>
            <button class="checklist-item-delete" title="删除"><i class="fa-solid fa-trash-can"></i></button>
        `;
        
        // 绑定勾选事件
        chkItem.querySelector("input").addEventListener("change", (e) => {
            item.checked = e.target.checked;
            chkItem.classList.toggle("checked", item.checked);
            updateAndSaveReport();
        });
        
        // 绑定删除事件
        chkItem.querySelector(".checklist-item-delete").addEventListener("click", () => {
            checklistItems.splice(index, 1);
            renderChecklistUI();
            updateAndSaveReport();
        });
        
        container.appendChild(chkItem);
    });
}

// 添加新的清单项
document.getElementById("btn-add-checklist-item").addEventListener("click", () => {
    const textEl = document.getElementById("add-chk-text");
    const typeEl = document.getElementById("add-chk-type");
    const text = textEl.value.trim();
    
    if (!text) {
        alert("请输入文件项名称");
        return;
    }
    
    checklistItems.push({
        text: text,
        checked: false,
        category: typeEl.value
    });
    
    textEl.value = "";
    renderChecklistUI();
    updateAndSaveReport();
});

// ==========================================================================
// 任务 11：解析与渲染交互式 WBS 执行计划表
// ==========================================================================
function parseAndRenderWBS() {
    const sectionContent = extractSection(currentReportMd, 11);
    wbsItems = []; // 清空
    
    if (!sectionContent) return;
    
    const lines = sectionContent.split("\n");
    lines.forEach(line => {
        const trimmed = line.trim();
        // 排除表头和分割线 (必须包含 |)
        if (trimmed.startsWith("|") && !trimmed.includes("---") && !trimmed.includes("核心工作项")) {
            // 切割字段，去空格
            const cols = trimmed.split("|").map(c => c.trim()).filter((c, idx, arr) => idx > 0 && idx < arr.length - 1);
            
            if (cols.length >= 6) {
                // 如果没有第 7 列(状态)，我们默认设为 'todo'
                let status = "todo";
                if (cols.length >= 7) {
                    const statusText = cols[6].toLowerCase();
                    if (statusText.includes("完成") || statusText.includes("done") || statusText.includes("x") || statusText.includes("已完成")) {
                        status = "done";
                    } else if (statusText.includes("进行中") || statusText.includes("progress") || statusText.includes("doing")) {
                        status = "inprogress";
                    }
                }
                
                wbsItems.push({
                    stage: cols[0],
                    task: cols[1],
                    ref: cols[2],
                    owner: cols[3],
                    deadline: cols[4],
                    deliverable: cols[5],
                    status: status
                });
            }
        }
    });
    
    renderWBSUI();
}

function renderWBSUI() {
    const tbody = document.getElementById("wbs-table-body");
    tbody.innerHTML = "";
    
    wbsItems.forEach((item, index) => {
        const tr = document.createElement("tr");
        
        tr.innerHTML = `
            <td><span class="wbs-stage-badge stage-${item.stage}">${item.stage}</span></td>
            <td>${item.task}</td>
            <td>${item.ref}</td>
            <td class="wbs-editable" data-field="owner">${item.owner || "-"}</td>
            <td class="wbs-editable" data-field="deadline">${item.deadline || "-"}</td>
            <td>${item.deliverable}</td>
            <td>
                <select class="wbs-status-select ${item.status}">
                    <option value="todo" ${item.status === 'todo' ? 'selected' : ''}>待办 (Todo)</option>
                    <option value="inprogress" ${item.status === 'inprogress' ? 'selected' : ''}>进行中 (Doing)</option>
                    <option value="done" ${item.status === 'done' ? 'selected' : ''}>已完成 (Done)</option>
                </select>
            </td>
            <td>
                <button class="btn-delete-row" title="删除"><i class="fa-solid fa-trash-can"></i></button>
            </td>
        `;
        
        // A. 状态切换
        const statusSelect = tr.querySelector(".wbs-status-select");
        statusSelect.addEventListener("change", (e) => {
            statusSelect.className = `wbs-status-select ${e.target.value}`;
            item.status = e.target.value;
            updateAndSaveReport();
        });
        
        // B. 双击/点击编辑字段 (责任人、截止时间)
        tr.querySelectorAll(".wbs-editable").forEach(cell => {
            cell.addEventListener("click", () => {
                if (cell.querySelector("input")) return; // 已经在编辑中
                
                const fieldName = cell.getAttribute("data-field");
                const currentVal = cell.textContent === "-" ? "" : cell.textContent;
                
                const input = document.createElement("input");
                input.className = "wbs-cell-input";
                input.value = currentVal;
                
                cell.innerHTML = "";
                cell.appendChild(input);
                input.focus();
                
                // 失去焦点或按回车保存
                const finishEdit = () => {
                    const newVal = input.value.trim() || "-";
                    item[fieldName] = newVal;
                    cell.textContent = newVal;
                    updateAndSaveReport();
                };
                
                input.addEventListener("blur", finishEdit);
                input.addEventListener("keypress", (e) => {
                    if (e.key === "Enter") {
                        finishEdit();
                    }
                });
            });
        });
        
        // C. 删除工作项
        tr.querySelector(".btn-delete-row").addEventListener("click", () => {
            wbsItems.splice(index, 1);
            renderWBSUI();
            updateAndSaveReport();
        });
        
        tbody.appendChild(tr);
    });
}

// 追加 WBS 任务
document.getElementById("btn-add-wbs-item").addEventListener("click", () => {
    const stage = document.getElementById("add-wbs-stage").value;
    const task = document.getElementById("add-wbs-task").value.trim();
    const ref = document.getElementById("add-wbs-ref").value.trim() || "-";
    const owner = document.getElementById("add-wbs-owner").value.trim() || "-";
    const deadline = document.getElementById("add-wbs-deadline").value.trim() || "-";
    const deliverable = document.getElementById("add-wbs-deliverable").value.trim() || "-";
    
    if (!task) {
        alert("请输入核心工作项内容");
        return;
    }
    
    wbsItems.push({
        stage,
        task,
        ref,
        owner,
        deadline,
        deliverable,
        status: "todo"
    });
    
    // 清空表单
    document.getElementById("add-wbs-task").value = "";
    document.getElementById("add-wbs-ref").value = "";
    document.getElementById("add-wbs-owner").value = "";
    document.getElementById("add-wbs-deadline").value = "";
    document.getElementById("add-wbs-deliverable").value = "";
    
    renderWBSUI();
    updateAndSaveReport();
});

// ==========================================================================
// 重新拼接报告并存盘 (Checklist & WBS Sync Logic)
// ==========================================================================
async function updateAndSaveReport() {
    // 1. 组装第九部分 markdown 字符串
    let checklistMd = "### 第九部分：投标文件物理编制清单（双向核对表）\n";
    checklistMd += "> **系统提示：供商务与方案团队在最后封标前，作为 Check系统 逐项打勾核对。**\n\n";
    
    const cats = {
        business: "#### 1. 商务及资质文件清单",
        technical: "#### 2. 技术及服务文件清单",
        pricing: "#### 3. 报价文件清单"
    };
    
    for (let catKey in cats) {
        checklistMd += `${cats[catKey]}\n`;
        const items = checklistItems.filter(i => i.category === catKey);
        if (items.length === 0) {
            checklistMd += "* [ ] (暂无)\n";
        } else {
            items.forEach(i => {
                checklistMd += `- [${i.checked ? 'x' : ' '}] ${i.text}\n`;
            });
        }
        checklistMd += "\n";
    }
    
    // 2. 组装第十一部分 markdown 字符串
    let wbsMd = "### 第十一部分：项目协同与执行计划表（WBS）\n";
    wbsMd += "> **系统提示：自动将上述解析结果转化为项目组的敏捷推进计划。**\n\n";
    wbsMd += "| 阶段 | 核心工作项 | 对应标书章节/页码 | 建议责任人 | 截止时间建议 | 交付物标准 | 状态 |\n";
    wbsMd += "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n";
    
    wbsItems.forEach(i => {
        const statusText = i.status === 'done' ? '已完成' : (i.status === 'inprogress' ? '进行中' : '未开始');
        wbsMd += `| ${i.stage} | ${i.task} | ${i.ref} | ${i.owner} | ${i.deadline} | ${i.deliverable} | ${statusText} |\n`;
    });
    
    // 3. 将第九与第十一部分，替换回 currentReportMd
    const oldPart9 = extractSection(currentReportMd, 9);
    const oldPart11 = extractSection(currentReportMd, 11);
    
    let nextMd = currentReportMd;
    if (oldPart9) {
        nextMd = nextMd.replace(oldPart9, checklistMd.trim());
    }
    if (oldPart11) {
        nextMd = nextMd.replace(oldPart11, wbsMd.trim());
    }
    
    currentReportMd = nextMd;
    
    // 4. 发送给后台静默存盘
    try {
        await fetch("/api/report/update", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                session_id: currentSessionId,
                report_md: currentReportMd
            })
        });
        
        // 更新完整报告的渲染
        el.reportContainer.querySelector("#markdown-full-content").innerHTML = marked.parse(currentReportMd);
        
    } catch (e) {
        console.error("同步失败:", e);
    }
}

// 导出 Markdown 报告
el.btnExportMarkdown.addEventListener("click", () => {
    if (!currentReportMd) return;
    
    const blob = new Blob([currentReportMd], { type: "text/markdown;charset=utf-8" });
    const link = document.createElement("a");
    link.href = URL.createObjectURL(blob);
    
    const pureName = currentFileName.replace(/\.[^/.]+$/, "");
    link.download = `${pureName}_招标深度解析报告.md`;
    link.click();
});

// 导出 Word 报告
el.btnExportDocx.addEventListener("click", () => {
    if (!currentSessionId) return;
    window.location.href = `/api/report/export-docx/${currentSessionId}`;
});


// ==========================================================================
// 智能问答 Q&A 侧边栏逻辑
// ==========================================================================
function resetChatMessages() {
    el.chatMessages.innerHTML = `
        <div class="chat-message system">
            <div class="message-bubble">
                您好！我是您的 15 年招投标专家助手。我已经完整研读了本篇招标文件，您可以直接问我关于该标书的任何细节问题。
                <br><br>
                <strong>💡 您可以这样问：</strong>
                <ul>
                    <li onclick="quickAsk(this)">本项目的付款方式有什么潜在的垫资风险吗？</li>
                    <li onclick="quickAsk(this)">对项目经理的资质证书、社保有何具体规定？</li>
                    <li onclick="quickAsk(this)">关于技术要求，有要求现场演示或防排他参数吗？</li>
                </ul>
            </div>
        </div>
    `;
}

function initChatEvents() {
    el.chatForm.addEventListener("submit", (e) => {
        e.preventDefault();
        const text = el.chatInput.value.trim();
        if (!text) return;
        
        askQuestion(text);
        el.chatInput.value = "";
    });
}

// 快速提问点击
window.quickAsk = function(liEl) {
    askQuestion(liEl.textContent);
};

async function askQuestion(query) {
    if (!currentSessionId) return;
    
    // A. 展现用户气泡
    appendMessage(query, "user");
    
    // B. 展示系统正在分析的气泡
    const loadingMsgEl = appendMessage('<i class="fa-solid fa-spinner fa-spin"></i> 专家研读标书并回复中...', "system");
    
    try {
        const response = await fetch("/api/chat", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                session_id: currentSessionId,
                query: query,
                provider: el.providerSelect.value,
                model: el.modelInput.value
            })
        });
        
        if (!response.ok) {
            throw new Error("模型应答失败");
        }
        
        const data = await response.json();
        
        // C. 用真正的回答覆盖 loading 气泡
        loadingMsgEl.querySelector(".message-bubble").innerHTML = marked.parse(data.answer);
        
    } catch (e) {
        loadingMsgEl.querySelector(".message-bubble").innerHTML = `<span style="color: var(--color-danger);"><i class="fa-solid fa-triangle-exclamation"></i> 回答出错: ${e.message}</span>`;
    }
    
    // 滚动到底部
    el.chatMessages.scrollTop = el.chatMessages.scrollHeight;
}

function appendMessage(htmlContent, sender) {
    const msg = document.createElement("div");
    msg.className = `chat-message ${sender}`;
    msg.innerHTML = `
        <div class="message-bubble">
            ${htmlContent}
        </div>
    `;
    el.chatMessages.appendChild(msg);
    el.chatMessages.scrollTop = el.chatMessages.scrollHeight;
    return msg;
}

// ==========================================================================
// 历史记录列表加载
// ==========================================================================
async function loadHistoryList() {
    try {
        const response = await fetch("/api/history");
        if (!response.ok) return;
        const list = await response.json();
        
        el.historyList.innerHTML = "";
        
        if (list.length === 0) {
            el.historyList.innerHTML = `<li class="history-empty">暂无解析历史</li>`;
            return;
        }
        
        list.forEach(item => {
            const li = document.createElement("li");
            li.className = "history-item";
            
            const sizeMb = (item.file_size / 1024 / 1024).toFixed(2);
            const date = new Date(item.uploaded_at).toLocaleDateString();
            
            li.innerHTML = `
                <div class="history-item-info">
                    <span class="history-name" title="${item.file_name}">${item.file_name}</span>
                    <span class="history-date">${date} • ${sizeMb} MB</span>
                </div>
                <button class="history-delete-btn" title="删除记录"><i class="fa-solid fa-trash-can"></i></button>
            `;
            
            // 点击载入历史记录
            li.addEventListener("click", (e) => {
                // 如果点击的是删除按钮，不触发载入
                if (e.target.closest(".history-delete-btn")) return;
                loadReport(item.session_id);
            });
            
            // 删除历史记录
            li.querySelector(".history-delete-btn").addEventListener("click", async (e) => {
                e.stopPropagation();
                if (confirm(`确定要删除 ${item.file_name} 的解析记录吗？`)) {
                    await fetch(`/api/report/${item.session_id}`, { method: "DELETE" });
                    
                    // 如果被删除的是当前打开的记录，清空界面
                    if (currentSessionId === item.session_id) {
                        currentSessionId = "";
                        currentReportMd = "";
                        currentFileName = "";
                        pageCount = 0;
                        el.reportContainer.style.display = "none";
                        el.chatSidebar.style.display = "none";
                        el.welcomeState.style.display = "flex";
                    }
                    
                    loadHistoryList();
                }
            });
            
            el.historyList.appendChild(li);
        });
    } catch (e) {
        console.error("加载历史失败:", e);
    }
}
