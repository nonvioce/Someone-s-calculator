#!/usr/bin/env python3
"""生成静态资产 native/app/src/main/assets/function_signatures.json。

数据来源（只在本地生成，CI 不联网）：
  · 函数清单：native/app/src/main/assets/functions.json
  · 签名：/tmp/symja-sources.jar 里 doc/functions/<Name>.md 第一个代码块
  · 示例：symja-audit/src/test/resources/functions.json 的 example 字段

用法：python3 native/tools/generate_function_signatures.py [sources.jar]
"""
import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FUNCTIONS_JSON = ROOT / "native/app/src/main/assets/functions.json"
EXAMPLES_JSON = ROOT / "symja-audit/src/test/resources/functions.json"
OUT = ROOT / "native/app/src/main/assets/function_signatures.json"
SOURCES_JAR = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("/tmp/symja-sources.jar")

SIG_RE = re.compile(r"```[^\n]*\n(.*?)\n```", re.S)
# 首个代码块第一行：`Name(a, b)`，允许参数里带嵌套括号（如 `f(var)`）。
CALL_RE = re.compile(r"^\s*([A-Za-z][A-Za-z0-9]*)\s*\((.*)\)\s*$")


def split_params(body: str):
    """按顶层逗号切分参数（忽略 {} / [] / () 内的逗号）。"""
    body = body.strip()
    if not body:
        return []
    parts, buf, depth = [], [], 0
    for ch in body:
        if ch in "{[(":
            depth += 1
        elif ch in "}])":
            depth -= 1
        if ch == "," and depth == 0:
            parts.append("".join(buf).strip())
            buf = []
        else:
            buf.append(ch)
    parts.append("".join(buf).strip())
    return [p for p in parts if p]


def extract_signature(md: str):
    """返回 (params, signatures) 或 None。多签名用 | 分隔，params 取第一条。"""
    m = SIG_RE.search(md)
    if not m:
        return None
    block = m.group(1).strip()
    # 文档里偶尔一行多条签名，用 | 分隔
    parts = [p.strip() for p in block.split("|")]
    parsed = []
    for part in parts:
        # 只取第一行（通常就是签名）；去掉 `Map(f, expr)  or  f /@ expr` 这类尾部替代写法
        line = part.splitlines()[0].strip() if part.splitlines() else ""
        line = re.split(r"\s+or\s+", line, maxsplit=1)[0].strip()
        cm = CALL_RE.match(line)
        if cm:
            parsed.append({"name": cm.group(1), "params": split_params(cm.group(2))})
        elif line:
            parsed.append({"raw": line})
    if not parsed:
        return None
    first = parsed[0]
    if "params" in first:
        params = first["params"]
        signatures = [p["params"] for p in parsed if "params" in p]
        return params, signatures
    # 无法解析成 Name(...) 的代码块：原样记录
    return None, [block]


def main():
    funcs = json.loads(FUNCTIONS_JSON.read_text(encoding="utf-8"))["functions"]
    examples = {x["name"]: x.get("example", "") for x in json.loads(
        EXAMPLES_JSON.read_text(encoding="utf-8"))}
    z = zipfile.ZipFile(SOURCES_JAR)
    names = set(z.namelist())

    out = {}
    missing_doc = []
    missing_sig = []
    for entry in funcs:
        name = entry["name"]
        doc_path = f"doc/functions/{name}.md"
        params = None
        signatures = None
        if doc_path in names:
            md = z.read(doc_path).decode("utf-8", errors="replace")
            res = extract_signature(md)
            if res is not None:
                params, signatures = res
        if params is None:
            # 查不到签名：省略或用 ["..."]，这里省略并在报告里列名
            missing_doc.append(name)
            continue
        item = {"params": params}
        if signatures and len(signatures) > 1:
            item["signatures"] = signatures
        if examples.get(name):
            item["example"] = examples[name]
        out[name] = item

    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                   encoding="utf-8")
    print(f"total={len(funcs)} covered={len(out)} missing={len(missing_doc)}")
    print("missing_list=" + ",".join(missing_doc))
    print(f"out={OUT} bytes={OUT.stat().st_size}")


if __name__ == "__main__":
    main()
