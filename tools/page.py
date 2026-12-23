"""Makes the app's page from the working page.

Usage: python3 tools/page.py working-page.html
Leaves out everything marked <sample> and adds tools/app.js, the phone side of the page.
"""
import pathlib, re, sys

here = pathlib.Path(__file__).parent
s = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
s = re.sub(r"/\*<sample>\*/.*?/\*</sample>\*/", "", s, flags=re.S)
s = re.sub(r"<!--sample-->.*?<!--/sample-->", "", s, flags=re.S)
s, n = re.subn(r'<div class="sub">1\.0\.0</div>', '<div class="sub">${NH.version()}</div>', s); assert n == 1
app = (here / "app.js").read_text(encoding="utf-8")
assert s.count("</script>") == 1
s = s.replace("</script>", app + "</script>")
for bad in ("For Testing", "Sample ", "<sample>", "mine:start", "MINE", "STORE", "localStorage", "name@gmail", "http://", "https://fonts"):
    hits = [m.start() for m in re.finditer(re.escape(bad), s)]
    if bad == "http://":
        hits = [i for i in hits if not s[i:].startswith("http://www.w3.org")]
    assert not hits, (bad, s[max(0, hits[0] - 80):hits[0] + 80])
out = here.parent / "app/src/main/assets/index.html"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(s, encoding="utf-8")
print("page:", len(s), "characters")
