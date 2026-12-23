/* The phone side of the page: saving, reminders, Google Drive backup and permissions.
   tools/page.py adds this after the page's own script. NH is the bridge to the phone. */
let UI={},S,unreadable=false;
const ALARMPAGE=/^#(alarm|done)=/.exec(location.hash);
const PHOTOS=new Map();
function photoKey(d){let k=PHOTOS.get(d);if(k)return k;let a=2166136261,b=5381;for(let i=0;i<d.length;i++){const c=d.charCodeAt(i);a=Math.imul(a^c,16777619);b=Math.imul(b,33)^c}
 k=(a>>>0).toString(36)+(b>>>0).toString(36)+d.length.toString(36);if(!NH.putPhoto(k,d.slice(d.indexOf(',')+1)))return null;PHOTOS.set(d,k);return k}
const pack=()=>JSON.stringify({ui:UI,s:S},(k,v)=>{if(typeof v!=='string'||!v.startsWith('data:image/'))return v;const p=photoKey(v);return p?'photo:'+p:v});
const unpack=t=>JSON.parse(t,(k,v)=>{const m=typeof v==='string'&&/^photo:([a-z0-9]+)$/.exec(v);if(!m)return v;const b=NH.photo(m[1]);if(!b)return v;const d='data:image/jpeg;base64,'+b;PHOTOS.set(d,m[1]);return d});
const good=o=>o&&o.s&&['logs','dates','products','rem','hist'].every(k=>Array.isArray(o.s[k]))&&o.s.r&&o.s.wig;
const isEmpty=()=>!S.logs.length&&!S.dates.length&&!S.products.length&&!Object.keys(S.wig).length;
const nowDay=()=>{const d=new Date();return d.getFullYear()+'-'+pad(d.getMonth()+1)+'-'+pad(d.getDate())};
function load(){const t=NH.load();if(t){try{const o=unpack(t);if(!good(o))throw 0;UI=o.ui||{};S=o.s;return}catch(e){NH.broken();unreadable=true}}UI={};S=blank()}
function save(){NH.save(pack());schedule()}

/* every ring the phone should set. Past times are skipped by the phone. */
function rings(){const out=[];if(!S.r.on)return out;
 for(const r of S.rem){if(!r.on)continue;let ds=[];
  if(r.type==='days'){const last=lastDone(r);for(let i=0;i<70&&ds.length<30;i++){const x=addDays(TODAY,i);if(r.days.includes(dt(x).getDay())&&x!==last&&!(r.end&&x>r.end))ds.push(x)}}
  else{const d=nextDue(r);if(d)ds=[d]}
  for(const d of ds){const at=new Date(d+'T'+r.time+':00').getTime(),o={id:r.id,at,title:r.name,note:r.note||'',silent:r.sound==='silent',snooze:+(r.snooze||S.r.snooze),volume:+S.r.vol,pre:0};
   out.push(o);if(+r.pre)out.push({...o,at:at-r.pre*60000,pre:+r.pre})}}
 return out.sort((a,b)=>a.at-b.at).slice(0,200)}
function schedule(){NH.schedule(JSON.stringify(rings()))}

/* permissions, as the phone reports them */
let chain=null;
const perms=()=>JSON.parse(NH.perms());
const sampleSetup=setup;
setup=function(){UI.perm=perms();sampleSetup()};
const nextPerm=()=>{const P=perms();return PERMS.map(x=>x[0]).find(k=>!P[k]&&!chain.has(k))};
function ask_next(){const k=nextPerm();if(!k){chain=null;return}chain.add(k);NH.allow(k)}
A.allow=k=>{chain=null;NH.allow(k)};
A.allowall=()=>{const P=perms();if(PERMS.every(x=>P[x[0]]))return shut();chain=new Set();ask_next()};

A.copywig=()=>{if(NH.copy(WIG.filter(([k])=>S.wig[k]!=null).map(([k,n])=>n+': '+S.wig[k]+' in').join('\n')))toast('Copied')};

/* a reminder that is finished with must not ring again from an earlier snooze */
const sampleDone=markDone;markDone=function(r,date){NH.unsnooze(r.id);sampleDone(r,date)};
const sampleRdel=A.rdel;A.rdel=()=>{const id=D.id;NH.unsnooze(id);sampleRdel()};
const sampleToggle=A.rtoggle;A.rtoggle=id=>{NH.unsnooze(id);sampleToggle(id)};

/* backup */
const askTwo=(title,note,no,yes,fn)=>sheet(`<h3>${title}</h3>${note?`<div class="sub" style="text-align:center">${note}</div>`:''}<div class="btns"><button class="btn out" data-s="no">${no}</button><button class="btn" data-s="yes">${yes}</button></div>`,k=>{closeSheet();if(k==='yes')fn()});
let busy='',byHand=false;
function drive(op,hand){if(busy)return hand&&toast('One Moment');busy=op;byHand=!!hand;if(hand)toast(op==='restore'?'Restoring…':op==='backup'?'Backing Up…':'Connecting…');NH.drive(op,op==='backup'?pack():'')}
function backUp(hand){if(!UI.drive)return;if(isEmpty())return hand&&toast('Nothing to Back Up Yet');
 if(!hand&&(!UI.synced||UI.auto===false||UI.lastDay===nowDay()))return;drive('backup',hand)}
function restored(s){S=s;UI.synced=true;D=null;save();root('home');toast('Restored')}
window.onDrive=(op,ok,info)=>{const hand=byHand;busy='';adopt();
 if(!ok){if(hand)toast(info||'Couldn’t Reach Google Drive');return}
 if(op==='connect'){const o=JSON.parse(info);UI.drive=true;UI.email=o.email;UI.synced=!o.has;save();render(true);toast('Connected');
  if(o.has)askTwo(isEmpty()?'Restore Your Backup?':'There’s a Backup in Your Drive',isEmpty()?'':'Restoring replaces what is on this phone.',isEmpty()?'Not Now':'Keep This Phone’s','Restore',()=>drive('restore',true));
  else backUp(false)}
 else if(op==='backup'){const d=new Date();UI.synced=true;UI.lastDay=nowDay();UI.last=fd(nowDay())+', '+clock(pad(d.getHours())+':'+pad(d.getMinutes()));save();if(cur().v==='backup')render(true);if(hand)toast('Backed Up')}
 else if(op==='restore'){let o=null;try{o=unpack(NH.driveData())}catch(e){}if(!good(o))return toast('That Backup Couldn’t Be Read');restored(o.s)}};
A.bauto=()=>{UI.auto=UI.auto===false;save();render(true)};
A.bon=()=>drive('connect',true);
A.bnow=()=>backUp(true);
A.brestore=()=>askTwo('Restore From Google Drive?','Restoring replaces what is on this phone.','Cancel','Restore',()=>drive('restore',true));
A.boff=()=>sheet(`<h3>Disconnect Google Drive?</h3><div class="sub" style="text-align:center">Nothing is deleted. Your backups stay in Google Drive.</div><div class="btns"><button class="btn out" data-s="no">Cancel</button><button class="btn del red" data-s="yes">Disconnect</button></div>`,k=>{closeSheet();if(k==='yes'){UI.drive=false;UI.synced=false;UI.email='';save();render()}});
A.bfile=()=>{const i=document.createElement('input');i.type='file';i.accept='.json,application/json';
 i.onchange=async()=>{const f=i.files[0];if(!f)return;let o=null;try{o=JSON.parse(await f.text())}catch(e){}
  if(!good(o))return toast('That Isn’t a Hair History Backup');askTwo('Restore This Backup?','Restoring replaces what is on this phone.','Cancel','Restore',()=>restored(o.s))};i.click()};
const fileRow=()=>`<button class="row" data-a="bfile" style="width:100%"><span style="color:var(--acct);display:flex">${ic('logs',24)}</span><span class="g"><b>Restore From a File</b></span>${ic('go',18)}</button>`;
V.backup=()=>({title:'Backup & Restore',back:1,body:UI.drive?`<div class="card" style="display:flex;gap:14px;align-items:center;margin-top:0"><span class="ric">${ic('cloud',31,1)}</span><span><div class="big">Google Drive Connected</div><div class="sub">${esc(UI.email)}</div></span></div>
  <div class="card list">${swRow('Automatic Backup',UI.auto!==false,'bauto','<div class="sub">Once a day, when Hair History opens</div>')}<div class="row"><span style="color:var(--acct);display:flex">${ic('cloud',24)}</span><span class="g"><b>Backup Folder</b><div class="sub">My Drive › Hair History Backups</div></span></div><div class="row"><span class="g"><b>Last Backup</b><div class="sub">${esc(UI.last||'Not Backed Up Yet')}</div></span></div>${fileRow()}</div>
  <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:14px"><button class="btn" data-a="bnow">Back Up Now</button><button class="btn line" data-a="brestore">Restore</button></div>
  <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:28px"><button class="btn del red" data-a="boff">Disconnect</button></div>`
  :`<div style="text-align:center;padding:10px 4px"><span class="ric" style="width:76px;height:76px;border-radius:38px;margin:auto">${ic('cloud',52,1)}</span><h2 style="margin:16px 0 8px">Back Up to Google Drive</h2><div class="sub">Keeps your hair logs, photos, dates, products and reminders safe if you change phones.</div><div style="display:flex;justify-content:center;margin-top:18px"><button class="btn" style="flex:none;width:auto;padding:0 30px" data-a="bon">Connect Google Drive</button></div><div class="sub" style="margin-top:10px">Hair History can’t see the rest of your Drive.</div></div><div class="card list">${fileRow()}</div>`});

/* the Android back button */
window.onBack=()=>{if(ALARMPAGE)return 'exit';
 if($('#setup'))return shut();if(ALARM)return A.aclose();
 if(!$('#sheet').hidden){closeSheet();render(true);return}
 if(TAB.psel)return A.selx();
 if(route.length>1)return A.back();
 if(route[0].v!=='home')return A.nav('home');
 return 'exit'};

/* take in what the full-screen reminder saved */
function adopt(){if(!NH.stale())return;load();if(!ALARMPAGE)render(true)}
function pending(){const id=NH.pending();if(id&&S.rem.some(r=>r.id===id)){D=null;root('reminders');A.rdone(id)}}
window.onResume=()=>{if(ALARMPAGE)return;
 if(nowDay()!==TODAY&&!D){location.reload();return}
 adopt();
 if($('#setup')){setup();if(chain)ask_next()}else if(cur().v==='reminders')render(true);
 pending();backUp(false)};

load();
if(ALARMPAGE){
 const[,kind,id]=/^#(alarm|done)=(.+)$/.exec(location.hash),r=S.rem.find(x=>x.id===id);
 const done=()=>{if(r.link)return NH.openToFinish(id);if(lastDone(r)!==TODAY)markDone(r,TODAY);NH.close()};
 if(!r)NH.close();else if(kind==='done')done();
 else{alarm(r);const b=ALARM.querySelectorAll('button');b[0].dataset.a='asnooze';b[1].dataset.a='adone';A.asnooze=()=>NH.snooze(id);A.adone=done}
}else{
 /* photos nothing uses any more go, but never when the saved file couldn't be read */
 if(!unreadable&&NH.load()){const keep=new Set(Array.from(pack().matchAll(/"photo:([a-z0-9]+)"/g),m=>m[1]));NH.tidy(JSON.stringify([...keep]))}
 render();if(!UI.seen)setup();schedule();pending();backUp(false)}
