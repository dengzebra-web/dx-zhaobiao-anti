import os
import uuid
import json
import logging
import traceback
from datetime import datetime
from fastapi import FastAPI, UploadFile, File, HTTPException, BackgroundTasks, Form
from fastapi.staticfiles import StaticFiles
from fastapi.responses import FileResponse, JSONResponse
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel
from typing import List, Optional

import doc_parser
import analyzer
import qa_service
import doc_generator

# 初始化日志
LOG_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "logs")
if not os.path.exists(LOG_DIR):
    os.makedirs(LOG_DIR)

logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s - %(name)s - %(levelname)s - %(message)s',
    handlers=[
        logging.FileHandler(os.path.join(LOG_DIR, "server.log"), encoding='utf-8'),
        logging.StreamHandler()
    ]
)
logger = logging.getLogger("zhaobiao-parser")

app = FastAPI(title="招标解析与合规应答专家系统")

# CORS 跨域配置
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# 确保文件夹存在
OUTPUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "output")
UPLOAD_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "uploads")
for d in [OUTPUT_DIR, UPLOAD_DIR]:
    if not os.path.exists(d):
        os.makedirs(d)

# 全局内存字典，用于存储正在进行的解析进度
analysis_progress = {} # session_id -> {"status": "...", "percent": 0, "error": None}

# ========== 模型 ==========
class AnalyzeRequest(BaseModel):
    session_id: str
    provider: Optional[str] = None
    model: Optional[str] = None

class ChatRequest(BaseModel):
    session_id: str
    query: str
    provider: Optional[str] = None
    model: Optional[str] = None

class UpdateReportRequest(BaseModel):
    session_id: str
    report_md: str

# ========== 辅助函数 ==========
def get_session_file_path(session_id: str) -> str:
    return os.path.join(OUTPUT_DIR, f"{session_id}.json")

def load_session(session_id: str) -> dict:
    path = get_session_file_path(session_id)
    if not os.path.exists(path):
        raise HTTPException(status_code=404, detail="解析记录未找到")
    with open(path, 'r', encoding='utf-8') as f:
        return json.load(f)

def save_session(session_id: str, data: dict):
    path = get_session_file_path(session_id)
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False, indent=2)

# ========== 异步后台任务 ==========
def run_background_analysis(session_id: str, provider: str, model: str):
    try:
        logger.info(f"开始后台解析任务: {session_id}, provider: {provider}, model: {model}")
        session_data = load_session(session_id)
        
        # 获取物理页面列表直接送入解析器，支持超长文档智能页面过滤
        pages = session_data["pages"]
        
        # 定义进度回调函数
        def update_progress(status_text: str, percentage: int):
            analysis_progress[session_id] = {
                "status": status_text,
                "percent": percentage,
                "error": None
            }
            logger.info(f"解析进度 [{session_id}]: {status_text} ({percentage}%)")
            
        # 运行三阶段深度解析流水线
        report_md = analyzer.analyze_document_pipeline(
            pages, 
            provider=provider, 
            model=model,
            progress_callback=update_progress
        )
        
        # 保存分析结果
        session_data["report_md"] = report_md
        session_data["analyzed_at"] = datetime.now().isoformat()
        session_data["ai_provider"] = provider
        session_data["ai_model"] = model
        save_session(session_id, session_data)
        
        analysis_progress[session_id] = {
            "status": "解析完成",
            "percent": 100,
            "error": None
        }
        logger.info(f"后台解析任务成功完成: {session_id}")
        
    except Exception as e:
        err_msg = str(e)
        logger.error(f"后台解析任务失败 [{session_id}]: {err_msg}")
        logger.error(traceback.format_exc())
        analysis_progress[session_id] = {
            "status": "解析失败",
            "percent": 100,
            "error": err_msg
        }

# ========== API 路由 ==========

@app.get("/api/health")
async def health():
    return {"status": "ok", "timestamp": datetime.now().isoformat()}

@app.post("/api/upload")
async def upload_file(file: UploadFile = File(...)):
    """
    上传招标文件，并执行段落与表格文本提取
    """
    logger.info(f"接收到文件上传请求: {file.filename}")
    ext = os.path.splitext(file.filename)[1].lower()
    if ext not in ['.pdf', '.docx']:
        raise HTTPException(status_code=400, detail="不支持的文件类型，请上传 PDF 或 DOCX 文件。")
        
    session_id = str(uuid.uuid4())
    temp_path = os.path.join(UPLOAD_DIR, f"{session_id}{ext}")
    
    try:
        # 写入临时文件
        with open(temp_path, "wb") as f:
            content = await file.read()
            f.write(content)
            
        # 解析文本并生成分页列表
        pages = doc_parser.extract_document_text(temp_path)
        
        # 初始会话数据
        session_data = {
            "session_id": session_id,
            "file_name": file.filename,
            "file_size": len(content),
            "uploaded_at": datetime.now().isoformat(),
            "pages": pages,
            "report_md": "",
            "analyzed_at": None,
            "ai_provider": None,
            "ai_model": None
        }
        
        # 保存会话到文件
        save_session(session_id, session_data)
        
        # 删除临时上传文件以节省空间
        if os.path.exists(temp_path):
            os.remove(temp_path)
            
        return {
            "session_id": session_id,
            "file_name": file.filename,
            "page_count": len(pages),
            "status": "uploaded"
        }
        
    except Exception as e:
        logger.error(f"文件处理失败: {str(e)}")
        logger.error(traceback.format_exc())
        if os.path.exists(temp_path):
            os.remove(temp_path)
        raise HTTPException(status_code=500, detail=f"文件解析提取失败: {str(e)}")

@app.post("/api/analyze")
async def analyze_document(req: AnalyzeRequest, background_tasks: BackgroundTasks):
    """
    触发大模型解析流水线（异步执行）
    """
    session_id = req.session_id
    session_data = load_session(session_id)
    
    # 检查是否已在解析中
    if session_id in analysis_progress and analysis_progress[session_id]["percent"] < 100:
        return {"session_id": session_id, "status": "already_running"}
        
    # 初始化进度
    analysis_progress[session_id] = {
        "status": "已提交解析任务...",
        "percent": 0,
        "error": None
    }
    
    # 放入后台执行
    background_tasks.add_task(
        run_background_analysis,
        session_id=session_id,
        provider=req.provider,
        model=req.model
    )
    
    return {"session_id": session_id, "status": "started"}

@app.get("/api/progress/{session_id}")
async def get_progress(session_id: str):
    """
    轮询获取解析进度
    """
    if session_id not in analysis_progress:
        # 检查是否已经存在解析好的结果
        try:
            session_data = load_session(session_id)
            if session_data.get("report_md"):
                return {"status": "解析完成", "percent": 100, "error": None}
            else:
                return {"status": "未开始", "percent": 0, "error": None}
        except Exception:
            raise HTTPException(status_code=404, detail="未找到该会话")
            
    return analysis_progress[session_id]

@app.get("/api/report/{session_id}")
async def get_report(session_id: str):
    """
    获取分析报告与原始数据
    """
    session_data = load_session(session_id)
    return {
        "session_id": session_data["session_id"],
        "file_name": session_data["file_name"],
        "uploaded_at": session_data["uploaded_at"],
        "analyzed_at": session_data.get("analyzed_at"),
        "report_md": session_data["report_md"],
        "page_count": len(session_data["pages"])
    }

@app.post("/api/report/update")
async def update_report(req: UpdateReportRequest):
    """
    更新报告内容（由前端交互式更新 WBS 或编制清单的复选框触发）
    """
    session_data = load_session(req.session_id)
    session_data["report_md"] = req.report_md
    save_session(req.session_id, session_data)
    return {"status": "ok"}

@app.post("/api/chat")
async def chat_with_doc(req: ChatRequest):
    """
    针对已解析文件的智能问答
    """
    session_data = load_session(req.session_id)
    pages = session_data["pages"]
    
    if not pages:
        raise HTTPException(status_code=400, detail="该文档没有任何解析出的文本，无法提问。")
        
    answer = qa_service.answer_document_query(
        query=req.query,
        pages=pages,
        provider=req.provider,
        model=req.model
    )
    return {"answer": answer}

@app.get("/api/history")
async def get_history_list():
    """
    获取本地所有已解析过的文件历史列表
    """
    history = []
    if not os.path.exists(OUTPUT_DIR):
        return history
        
    for file_name in os.listdir(OUTPUT_DIR):
        if file_name.endswith(".json"):
            path = os.path.join(OUTPUT_DIR, file_name)
            try:
                with open(path, 'r', encoding='utf-8') as f:
                    data = json.load(f)
                history.append({
                    "session_id": data["session_id"],
                    "file_name": data["file_name"],
                    "file_size": data.get("file_size", 0),
                    "uploaded_at": data["uploaded_at"],
                    "analyzed_at": data.get("analyzed_at"),
                    "has_report": bool(data.get("report_md"))
                })
            except Exception:
                pass
                
    # 按照上传时间倒序排序
    history.sort(key=lambda x: x["uploaded_at"], reverse=True)
    return history

@app.delete("/api/report/{session_id}")
async def delete_report(session_id: str):
    """
    删除单条解析历史记录
    """
    path = get_session_file_path(session_id)
    if os.path.exists(path):
        os.remove(path)
        # 清除内存进度
        if session_id in analysis_progress:
            del analysis_progress[session_id]
        return {"status": "ok"}
    raise HTTPException(status_code=404, detail="记录不存在")

@app.get("/api/report/export-docx/{session_id}")
async def export_report_docx(session_id: str):
    """
    导出解析报告为 Word (.docx) 文件
    """
    session_data = load_session(session_id)
    report_md = session_data.get("report_md")
    if not report_md:
        raise HTTPException(status_code=400, detail="报告尚未生成，无法导出")
        
    file_name = session_data["file_name"]
    pure_name = os.path.splitext(file_name)[0]
    
    # 在 uploads 目录下生成临时 docx 文件
    temp_docx_path = os.path.join(UPLOAD_DIR, f"{session_id}_report.docx")
    
    try:
        # 调用生成引擎
        doc_generator.generate_docx_from_markdown(
            report_md, 
            temp_docx_path, 
            title=f"《{pure_name}》招标文件深度解析报告"
        )
        
        # 导出文件
        download_name = f"{pure_name}_招标深度解析报告.docx"
        # 转换中文字符，防止 HTTP 头部下载文件名乱码
        import urllib.parse
        encoded_filename = urllib.parse.quote(download_name)
        
        headers = {
            "Content-Disposition": f"attachment; filename*=UTF-8''{encoded_filename}"
        }
        
        return FileResponse(
            temp_docx_path, 
            media_type="application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            headers=headers
        )
    except Exception as e:
        logger.error(f"导出 Word 失败: {str(e)}")
        logger.error(traceback.format_exc())
        raise HTTPException(status_code=500, detail=f"Word 报告生成失败: {str(e)}")

# ========== 静态文件挂载 ==========
static_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "static")
if not os.path.exists(static_path):
    os.makedirs(static_path)

@app.get("/")
async def read_index():
    return FileResponse(os.path.join(static_path, "index.html"))

# 必须将 static 目录挂载在末尾，否则会拦截上面的 API 路由
app.mount("/static", StaticFiles(directory=static_path), name="static")

if __name__ == "__main__":
    import uvicorn
    import argparse

    parser = argparse.ArgumentParser(description="招标解析与合规应答专家系统 - Web 服务")
    parser.add_argument("--host", default="127.0.0.1", help="监听地址")
    parser.add_argument("--port", type=int, default=31088, help="监听端口")
    args = parser.parse_args()

    logger.info(f"正在启动后台服务器，端口：{args.port}")
    uvicorn.run(app, host=args.host, port=args.port, log_level="warning")


