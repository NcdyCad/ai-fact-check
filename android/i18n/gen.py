"""
把 i18n/<語言>.txt（每行 key = 文字）轉成 Android 的 res/values-*/strings.xml。
用法：python gen.py
- en.txt 是基準（res/values），其他語言缺的字串會自動用英文。
- 會檢查每個翻譯的 %1$s 之類的參數跟英文一致，以及沒有多出英文沒有的 key。
- 值前後有空白要保留時，用雙引號包起來：sep = " · "
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent
RES = ROOT.parent / "app" / "src" / "main" / "res"
# 來源檔 → 資料夾（可以一份來源輸出到多個資料夾）
TARGETS = {
    "en": ["values"],
    "zh-TW": ["values-zh-rTW", "values-zh-rHK", "values-zh-rMO"],
    "zh-CN": ["values-zh"],
    "ja": ["values-ja"], "ko": ["values-ko"], "es": ["values-es"], "pt": ["values-pt"],
    "fr": ["values-fr"], "de": ["values-de"], "id": ["values-in"], "vi": ["values-vi"], "th": ["values-th"],
}
PH = re.compile(r"%(\d+)\$[-0-9]*[sd]")


def load(lang):
    out = {}
    for n, line in enumerate((ROOT / f"{lang}.txt").read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if " = " not in line:
            sys.exit(f"{lang}.txt:{n}: 缺少 ' = '")
        k, v = line.split(" = ", 1)
        k, v = k.strip(), v.strip()
        if len(v) >= 2 and v[0] == '"' and v[-1] == '"':
            v = v[1:-1]
        if k in out:
            sys.exit(f"{lang}.txt:{n}: 重複的 key {k}")
        out[k] = v
    return out


def esc(v):
    v = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    v = v.replace("\\", "\\\\").replace("\\\\n", "\\n").replace("'", "\\'").replace('"', '\\"')
    return '"' + v + '"'


def check(lang, k, v, base):
    a = sorted(PH.findall(base))
    b = sorted(PH.findall(v))
    if a != b:
        sys.exit(f"{lang}: {k} 的參數 {b} 跟英文 {a} 不一樣")
    if a and re.search(r"%(?!\d+\$|%)", v.replace("%%", "")):
        sys.exit(f"{lang}: {k} 有參數，單獨的 % 要寫成 %%")


def main():
    en = load("en")
    for lang, dirs in TARGETS.items():
        t = load(lang)
        extra = set(t) - set(en)
        if extra:
            sys.exit(f"{lang}: 英文沒有這些 key：{sorted(extra)}")
        missing = [k for k in en if k not in t]
        lines = ['<?xml version="1.0" encoding="utf-8"?>',
                 "<!-- 由 android/i18n/gen.py 產生，請改 i18n/*.txt 再重新產生 -->", "<resources>"]
        for k in en:
            if k not in t:
                continue
            check(lang, k, t[k], en[k])
            lines.append(f'    <string name="{k}">{esc(t[k])}</string>')
        lines.append("</resources>\n")
        for d in dirs:
            p = RES / d
            p.mkdir(exist_ok=True)
            (p / "strings.xml").write_text("\n".join(lines), encoding="utf-8")
        print(f"{lang:6s} {len(t):4d} 條" + (f"，缺 {len(missing)} 條用英文：{', '.join(missing[:6])}{'…' if len(missing) > 6 else ''}" if missing else ""))


if __name__ == "__main__":
    main()
