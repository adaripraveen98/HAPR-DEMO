import React from "react";

type Line = { left: string | null; right: string | null; type: "add" | "del" | "ctx" | "meta" };
type Hunk = { header: string; lines: Line[] };
type FileDiff = { oldName?: string; newName?: string; hunks: Hunk[]; meta: string[] };

function tokenizeJava(line: string) {
  const keywords = /\b(class|public|private|protected|void|int|boolean|return|if|else|for|while|new|import|package|throws|static|final)\b/g;
  return line.replace(keywords, (m) => `<span class="diff-kw">${m}</span>`);
}

function escapeHtml(s: string) {
  return s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}

function parseUnifiedFiles(diff: string): FileDiff[] {
  const lines = diff.split(/\r?\n/);
  const files: FileDiff[] = [];
  let curFile: FileDiff | null = null;
  let curHunk: Hunk | null = null;

  function pushHunk() {
    if (curHunk && curFile) {
      curFile.hunks.push(curHunk);
      curHunk = null;
    }
  }

  for (const raw of lines) {
    if (raw.startsWith("--- ")) {
      pushHunk();
      curFile = { oldName: raw.slice(4).trim(), newName: undefined, hunks: [], meta: [raw] };
      files.push(curFile);
      continue;
    }
    if (raw.startsWith("+++ ")) {
      if (!curFile) {
        curFile = { oldName: undefined, newName: raw.slice(4).trim(), hunks: [], meta: [raw] };
        files.push(curFile);
      } else {
        curFile.newName = raw.slice(4).trim();
        curFile.meta.push(raw);
      }
      continue;
    }
    if (raw.startsWith("@@")) {
      pushHunk();
      curHunk = { header: raw, lines: [] };
      continue;
    }
    if (!curHunk) {
      if (!curFile) {
        curFile = { oldName: undefined, newName: undefined, hunks: [], meta: [] };
        files.push(curFile);
      }
      curFile.meta.push(raw);
      continue;
    }

    if (raw === "") {
      curHunk.lines.push({ left: "", right: "", type: "ctx" });
      continue;
    }
    const sig = raw[0];
    const rest = raw.slice(1);
    if (sig === "+") {
      curHunk.lines.push({ left: null, right: rest, type: "add" });
    } else if (sig === "-") {
      curHunk.lines.push({ left: rest, right: null, type: "del" });
    } else {
      const content = raw.startsWith(" ") ? raw.slice(1) : raw;
      curHunk.lines.push({ left: content, right: content, type: "ctx" });
    }
  }
  pushHunk();
  return files;
}

export default function DiffViewer({ diff }: { diff: string }) {
  const files = React.useMemo(() => parseUnifiedFiles(diff ?? ""), [diff]);

  return (
    <div className="diff-viewer border border-border rounded overflow-hidden">
      {files.map((file, fi) => (
        <FileSection key={fi} file={file} index={fi} />
      ))}
      <style>{`
        .diff-kw { color: #9bd; font-weight:600 }
      `}</style>
    </div>
  );
}

function FileSection({ file, index }: { file: FileDiff; index: number }) {
  const [open, setOpen] = React.useState(true);

  const fileText = React.useMemo(() => {
    const parts: string[] = [];
    for (const m of file.meta) parts.push(m);
    for (const h of file.hunks) {
      parts.push(h.header);
      for (const l of h.lines) {
        if (l.type === "add") parts.push("+" + (l.right ?? ""));
        else if (l.type === "del") parts.push("-" + (l.left ?? ""));
        else parts.push(" " + (l.left ?? ""));
      }
    }
    return parts.join("\n");
  }, [file]);

  function copyAll() {
    navigator.clipboard.writeText(fileText).catch(() => {});
  }

  function downloadAll() {
    const blob = new Blob([fileText], { type: "text/plain" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = (file.newName || file.oldName || `diff-${index}`).replace(/[^a-zA-Z0-9._-]/g, "_");
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  }

  return (
    <section className="border-b border-border">
      <div className="flex items-center justify-between p-3 bg-[#0F0F0F]">
        <div>
          <div className="font-mono text-xs text-muted-foreground">{file.oldName ?? "-"} → {file.newName ?? "-"}</div>
        </div>
        <div className="flex items-center gap-2">
          <button onClick={copyAll} className="px-2 py-1 text-xs border rounded">Copy</button>
          <button onClick={downloadAll} className="px-2 py-1 text-xs border rounded">Download</button>
          <button onClick={() => setOpen((s) => !s)} className="px-2 py-1 text-xs border rounded">{open ? "Collapse" : "Expand"}</button>
        </div>
      </div>
      {open && (
        <div>
          <div className="grid grid-cols-2 text-xs font-code-sm">
            <div className="bg-[#060606] border-r border-border p-2 text-muted-foreground">Original</div>
            <div className="bg-[#060606] p-2 text-muted-foreground">Patched</div>
          </div>
          <div className="max-h-[420px] overflow-auto bg-[#0B0B0B]">
            {file.hunks.map((h, hi) => (
              <div key={hi} className="border-t border-border" id={`file-${index}-hunk-${hi}`}>
                <div className="px-3 py-1 text-[12px] bg-[#101010] text-accent font-mono">{h.header}</div>
                {h.lines.map((l, li) => {
                  const leftHtml = l.left == null ? "" : tokenizeJava(escapeHtml(l.left));
                  const rightHtml = l.right == null ? "" : tokenizeJava(escapeHtml(l.right));
                  const leftClass = l.type === "del" ? "bg-[#2A1111] text-red-300" : "";
                  const rightClass = l.type === "add" ? "bg-[#0F2A1F] text-green-300" : "";
                  return (
                    <div key={li} className="grid grid-cols-2">
                      <pre className={`m-0 p-2 whitespace-pre-wrap break-words text-[13px] ${leftClass}`} dangerouslySetInnerHTML={{ __html: leftHtml }} />
                      <pre className={`m-0 p-2 whitespace-pre-wrap break-words text-[13px] ${rightClass}`} dangerouslySetInnerHTML={{ __html: rightHtml }} />
                    </div>
                  );
                })}
                <div className="p-2 border-t border-border bg-[#060606]"><a className="text-xs" href={`#file-${index}-hunk-${hi}`}>Jump to hunk</a></div>
              </div>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
