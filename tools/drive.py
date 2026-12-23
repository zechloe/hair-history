"""Drives the real app on the emulator through its page, with made-up data. Used by restore-test.sh."""
import json, subprocess, time, urllib.request
import websocket

A = "app.hairhistory"
def adb(*c):
    return subprocess.run(["adb", *c], capture_output=True, text=True).stdout.strip()
def sh(c):
    return adb("shell", c)

class Page:
    def __init__(self, want):
        for _ in range(60):
            pid = sh("pidof " + A)
            if pid:
                adb("forward", "tcp:9333", "localabstract:webview_devtools_remote_" + pid)
                try:
                    pages = json.load(urllib.request.urlopen("http://localhost:9333/json"))
                except Exception:
                    pages = []
                for p in pages:
                    if want(p["url"]):
                        self.ws = websocket.create_connection(p["webSocketDebuggerUrl"], suppress_origin=True, timeout=30)
                        self.n = 0
                        time.sleep(1)
                        return
            time.sleep(1)
        raise AssertionError("no page")
    def js(self, code):
        self.n += 1
        self.ws.send(json.dumps({"id": self.n, "method": "Runtime.evaluate", "params": {"expression": code, "awaitPromise": True, "returnByValue": True}}))
        while True:
            m = json.loads(self.ws.recv())
            if m.get("id") == self.n:
                r = m["result"]
                assert "exceptionDetails" not in r, r
                return r["result"].get("value")

def shot(name):
    time.sleep(1.5)
    with open("screens/%s.png" % name, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def top():
    return sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'")
def saved():
    return json.loads(sh("run-as %s cat files/data/state.json" % A))
def main_page():
    return Page(lambda u: u.endswith("index.html"))

p = main_page()
time.sleep(6)
assert p.js("!!document.querySelector('#setup') && document.querySelector('#setup').offsetHeight > 300"), "no first-open screen"
shot("1-first-open")
print("permissions", p.js("NH.perms()"))
p.js("shut()")
shot("2-home")
# a log with a photo, a date and a measurement
p.js("""(()=>{const c=document.createElement('canvas');c.width=c.height=40;c.getContext('2d').fillRect(5,5,20,20);
S.logs.push({id:'l1',date:TODAY,method:'n',len:{crown:8},photos:[c.toDataURL('image/jpeg')]});
S.dates.push({id:'d1',date:TODAY,text:'My item',tags:[],cut:false,photos:[]});S.wig={date:TODAY,circ:22};save();render()})()""")
for v in ("settings", "backup", "remset", "reminders", "growth", "dates", "wig", "products"):
    p.js("go(%r)" % v)
    if v in ("settings", "backup"):
        shot("3-" + v)
    p.js("back0()")
# Drive can't work here (no Google account); it must say so and carry on
p.js("go('backup');A.bon()"); time.sleep(4); shot("4-drive-no-account")
sh("input keyevent BACK"); time.sleep(1)
if A not in top():
    sh("am start -n %s/.MainActivity" % A); time.sleep(2)
p = main_page()
p.js("root('home')")
# closed and opened again, everything is still there
sh("am force-stop " + A)
sh("am start -W -n %s/.MainActivity" % A)
p = main_page()
assert p.js("S.logs.length+','+S.dates.length+','+S.wig.circ") == "1,1,22"
assert p.js("S.logs[0].photos[0].slice(0,23)") == "data:image/jpeg;base64,"
assert p.js("(async()=>{const i=new Image();i.src=S.logs[0].photos[0];await i.decode();return i.naturalWidth})()") == 40
assert saved()["s"]["logs"][0]["photos"][0].startswith("photo:")
print("Everything came back after closing")
# back button: from a page to Home, then out
p.js("go('wig')"); sh("input keyevent BACK"); time.sleep(1); assert p.js("cur().v") == "home"
# a reminder rings full screen with the phone asleep
p.js("""(()=>{const r=S.rem[0];const t=new Date(Date.now()+90000);r.type='days';r.days=[0,1,2,3,4,5,6];
r.time=pad(t.getHours())+':'+pad(t.getMinutes());window.RID=r.id;save()})()""")
rid = p.js("window.RID")
sh("input keyevent HOME"); time.sleep(1); sh("input keyevent SLEEP")
for _ in range(150):
    if "AlarmActivity" in top():
        break
    time.sleep(1)
shot("5-ringing")
print(top())
assert "AlarmActivity" in top(), "the reminder did not come up"
assert "RingService" in sh("dumpsys activity services " + A)
a = Page(lambda u: "#alarm=" in u)
a.js("A.adone()"); time.sleep(3)
assert any(h["rid"] == rid for h in saved()["s"]["hist"]), "Done was not saved"
assert "RingService" not in sh("dumpsys activity services " + A)
print("Reminder rang, and Done was saved")
sh("input keyevent WAKEUP"); sh("wm dismiss-keyguard")
sh("am start -n %s/.MainActivity" % A); time.sleep(3)
p = main_page()
assert p.js("S.hist.some(h=>h.rid===%r)" % rid), "the app did not take in Done"
# restoring a backup file's contents replaces what is there
p.js("""restored({logs:[],dates:[{id:'d',date:'2020-01-01',text:'My item',tags:[],cut:true,photos:[]}],products:[],wig:{},hist:[],
rem:S.rem,r:S.r})""")
assert p.js("S.dates.length+','+S.logs.length") == "1,0"
p.js("go('reminders')"); shot("6-reminders")
