import re,json,os,sys
R=os.path.dirname(os.path.abspath(__file__))
IC={
"mail":"M4 6h16v12H4z M4 7l8 6 8-6","msg":"M4 5h16v11H9l-5 4z",
"phone":"M6 4h3l1.5 4-2 1.5a11 11 0 0 0 6 6l1.5-2 4 1.5v3a1.5 1.5 0 0 1-1.5 1.5A15 15 0 0 1 4.500 5.500 1.500 1.500 0 0 1 6 4z",
"camera":"M4 8h3l2-2.500h6L17 8h3v11H4z M12 10a3.200 3.200 0 1 0 0 6.400a3.200 3.200 0 0 0 0-6.400z",
"globe":"M12 3.500a8.500 8.500 0 1 0 0 17a8.500 8.500 0 0 0 0-17z M3.500 12h17 M12 3.500c3.500 4 3.500 13 0 17c-3.500-4-3.500-13 0-17z",
"music":"M9 17V6l10-2v11 M9 17a2.500 2.500 0 1 1-5 0a2.500 2.500 0 0 1 5 0z M19 15a2.500 2.500 0 1 1-5 0a2.500 2.500 0 0 1 5 0z",
"cal":"M5 6h14v13H5z M5 10h14 M9 4v4 M15 4v4",
"map":"M12 21s6.500-6.200 6.500-11a6.500 6.500 0 0 0-13 0c0 4.800 6.500 11 6.500 11z M12 7.800a2.200 2.200 0 1 0 0 4.400a2.200 2.200 0 0 0 0-4.400z",
"photo":"M4 5h16v14H4z M4 16l5-5 4 4 2.500-2.500L20 17 M15.500 8.500h.01","file":"M4 6h6l2 2h8v10H4z",
"clock":"M12 3.500a8.500 8.500 0 1 0 0 17a8.500 8.500 0 0 0 0-17z M12 7.500V12l3 2","note":"M6 4h9l4 4v12H6z M9 12h7 M9 16h5",
"scope":"M4 13l11-6 2 4-11 5.500z M16 6.500l2-1 2.500 5-2 1 M11 14.500L8 21 M12 14l3.500 7",
"hash":"M9.500 4l-2 16 M16.500 4l-2 16 M4 9h16 M4 15h16",
"bulb":"M9.500 20h5 M8.500 14.500a5.500 5.500 0 1 1 7 0c-.6.6-.8 1.300-.8 2.500H9.300c0-1.200-.2-1.900-.8-2.500z",
"lock":"M6 11h12v9H6z M8.500 11V8a3.500 3.500 0 0 1 7 0v3","temp":"M10 14V6a2 2 0 0 1 4 0v8a4 4 0 1 1-4 0z",
"drop":"M12 4c3 4 5.500 7 5.500 10a5.500 5.500 0 0 1-11 0C6.500 11 9 8 12 4z","plug":"M9 4v5 M15 4v5 M6.500 9h11v3a5.500 5.500 0 0 1-11 0z M12 17.500V21",
"search":"M11 5a6 6 0 1 0 0 12a6 6 0 0 0 0-12z M15.500 15.500L20 20","up":"M12 19V5 M6 11l6-6 6 6","back":"M15 5l-7 7 7 7","chev":"M9 5l7 7-7 7",
"grid":"M5 5h5v5H5z M14 5h5v5h-5z M5 14h5v5H5z M14 14h5v5h-5z","plus":"M12 5v14 M5 12h14","x":"M6 6l12 12 M18 6L6 18","check":"M5 12.500l4.500 4.500L19 7.500",
"stop":"M7 7h10v10H7z","mic":"M12 4a2.500 2.500 0 0 1 2.500 2.500v5a2.500 2.500 0 0 1-5 0v-5A2.500 2.500 0 0 1 12 4z M6.500 11.500a5.500 5.500 0 0 0 11 0 M12 17v3",
"sliders":"M4 8h8 M18 8h2 M4 16h2 M12 16h8 M15 5.500a2.500 2.500 0 1 0 0 5a2.500 2.500 0 0 0 0-5z M9 13.500a2.500 2.500 0 1 0 0 5a2.500 2.500 0 0 0 0-5z",
"chip":"M7 7h10v10H7z M10 3v4 M14 3v4 M10 17v4 M14 17v4 M3 10h4 M3 14h4 M17 10h4 M17 14h4","key":"M8 9a4 4 0 1 0 0 8a4 4 0 0 0 0-8z M12 13h9v3.500 M17 13v3",
"desk":"M4 5h16v11H4z M9 20h6 M12 16v4","book":"M12 7c-2-1.500-4.500-2-8-2v13c3.500 0 6 .5 8 2c2-1.500 4.500-2 8-2V5c-3.500 0-6 .5-8 2z M12 7v13",
"steer":"M5 19c0-7 4-10 13-10 M14 5l4 4-4 4","queue":"M5 7h14 M5 12h14 M5 17h8","term":"M4 5h16v14H4z M7.500 9.500l3 2.500-3 2.500 M13 15h4","bell":"M6 17h12l-1.500-2.500V10a4.500 4.500 0 0 0-9 0v4.500z M10.500 20h3",
"box":"M4 8l8-4 8 4v8l-8 4-8-4z M4 8l8 4 8-4 M12 12v8","plane":"M3.500 13l17-7-5 14-3.500-6z M12 14l8.500-8","moon":"M19 14.500A8 8 0 1 1 9.500 5a6.500 6.500 0 0 0 9.500 9.500z","sun":"M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8z M12 3v2 M12 19v2 M3 12h2 M19 12h2 M5.600 5.600l1.400 1.400 M17 17l1.400 1.400 M18.400 5.600L17 7 M7 17l-1.400 1.400","pause":"M9 6v12 M15 6v12",
"door":"M7 4h10v16H7z M4 20h16 M14 12h.01","fan":"M12 12c0-5 1-8 4-7s0 6-4 7z M12 12c5 0 8 1 7 4s-6 0-7-4z M12 12c0 5-1 8-4 7s0-6 4-7z M12 12c-5 0-8-1-7-4s6 0 7 4z",
}
AG={
"hermes":dict(n="Desk",c="#1560e8",d="M4 5.500h16v3.200H4z M4 10.400h11.500v3.200H4z M4 15.300h7.500v3.200H4z"),
"pi":dict(n="Scout",c="#0b6f6a",d="M12 5.500C7 5.500 3.500 9.500 2.300 12c1.200 2.500 4.700 6.500 9.700 6.500s8.500-4 9.700-6.500c-1.200-2.500-4.700-6.500-9.700-6.500z M12 8.300a3.700 3.700 0 1 1 0 7.400a3.700 3.700 0 0 1 0-7.400z"),
"claw":dict(n="Keeper",c="#bb2f28",d="M12 3.800L3 11.500h2.600V19.500h4.600v-5.200h3.600v5.200h4.600v-8H21z"),
"all":dict(n="Pi",c="#10212e",d="M4.500 6.500h15v3h-2.800V18h-3V9.500h-3.400V18h-3V9.500H4.500z"),
}
def icon(d,s,sw="1.8"): return f'<svg aria-hidden="true" width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" style="display: block; flex: none"><path d="{d}"></path></svg>'
def glyph(c,d,s,x=""): return f'<span aria-hidden="true" style="width: {s}px; height: {s}px; border-radius: 50%; background: {c}; display: grid; place-items: center; flex: none{x}"><svg width="{round(int(s)*.68)}" height="{round(int(s)*.68)}" viewBox="0 0 24 24" fill="#fff" fill-rule="evenodd"><path d="{d}"></path></svg></span>'
def app(ic,label,bg,badge="",dark="1"):
  b=glyph(AG[badge]["c"],AG[badge]["d"],22,"; position: absolute; right: -4px; bottom: -4px; box-shadow: 0 0 0 2px #fff") if badge else ""
  col="#fff" if dark=="1" else "#10212e"
  return f'<button type="button" style="border: 0; background: none; padding: 0; font: inherit; color: {col}; display: flex; flex-direction: column; align-items: center; gap: 7px; font-size: 13px"><span style="position: relative; width: 54px; height: 54px; border-radius: 50%; background: {bg}; color: #fff; display: grid; place-items: center">{icon(IC[ic],25)}{b}</span><span>{label}</span></button>'
def tabs(act,ink="#fff"):
  o=""
  for f,n in (("Reading","Reading"),("Main","Now"),("House","House")):
    on=n==act
    o+=f'<a href="{f}.dc.html" style="min-height: 44px; display: flex; align-items: center; text-decoration: none; color: {ink}; font-size: 17px; font-weight: {700 if on else 500}; opacity: {1 if on else .78}; border-bottom: 3px solid {ink if on else "transparent"}">{n}</a>'
  return f'<nav aria-label="Launcher pages" style="display: flex; align-items: center; gap: 22px; padding: 22px 22px 0; flex: none">{o}<span style="flex: 1"></span><a href="Agents.dc.html" aria-label="Agents" style="width: 44px; height: 44px; display: grid; place-items: center; color: {ink}">{icon(IC["queue"],23)}</a><a href="Connections.dc.html" aria-label="Settings" style="width: 44px; height: 44px; display: grid; place-items: center; color: {ink}; margin-right: -10px">{icon(IC["sliders"],23)}</a></nav>'
def bar(bg="#fff"):
  return f'<div style="position: absolute; left: 16px; right: 16px; bottom: 14px; height: 58px; border-radius: 29px; background: {bg}; display: flex; align-items: center; padding: 0 7px; box-shadow: 0 6px 22px rgba(8,22,34,.22)"><a href="Apps.dc.html" aria-label="All apps" style="width: 48px; height: 48px; display: grid; place-items: center; color: #10212e">{icon(IC["grid"],23)}</a><a href="Bar.dc.html" style="flex: 1; height: 48px; display: flex; align-items: center; color: #4a5c69; text-decoration: none; font-size: 17px">Ask or open anything</a><a href="Bar.dc.html" aria-label="Speak" style="width: 48px; height: 48px; border-radius: 50%; background: #10212e; color: #fff; display: grid; place-items: center">{icon(IC["mic"],22)}</a></div>'
def head(t,back,right=""):
  return f'<header style="padding: 22px 20px 0; display: flex; align-items: center; gap: 4px; flex: none"><a href="{back}.dc.html" aria-label="Back" style="width: 44px; height: 44px; margin-left: -12px; display: grid; place-items: center; color: #10212e">{icon(IC["back"],24)}</a><h1 style="margin: 0; font-size: 27px; font-weight: 700; letter-spacing: -.02em; flex: 1; line-height: 1.1">{t}</h1>{right}</header>'
def fade(c="#fff"):
  return f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: 92px; background: linear-gradient(transparent, {c} 45%); pointer-events: none"></div>'
def sub(act):
  o=""
  for f,n in (("Connections","Pi"),("Engine","Engine"),("Tools","Tools"),("Skills","Skills"),("Widgets","Widgets")):
    on=n==act
    o+=f'<a href="{f}.dc.html" style="min-height: 44px; display: flex; align-items: center; padding: 0 13px; border-radius: 22px; text-decoration: none; font-size: 15px; font-weight: 600; color: {"#fff" if on else "#10212e"}; background: {"#10212e" if on else "transparent"}">{n}</a>'
  return f'<nav aria-label="Settings sections" style="display: flex; justify-content: space-between; padding: 12px 14px 0; flex: none">{o}</nav>'
SW='<button type="button" role="switch" aria-checked="{{%s.on}}" aria-label="{{%s.n}}" onClick="{{%s.flip}}" style="border: 0; background: none; width: 52px; height: 44px; padding: 7px 0; flex: none"><span style="display: block; width: 52px; height: 30px; border-radius: 15px; padding: 3px; box-sizing: border-box; background: {{%s.bg}}"><span style="display: block; width: 24px; height: 24px; border-radius: 50%%; background: #fff; transform: {{%s.x}}; transition: transform .18s"></span></span></button>'
def mac(m):
  a=[x.strip() for x in m.group(1).split("|")];k=a[0];a=a[1:]
  if k=="i": return icon(IC[a[0]],*a[1:])
  if k=="g": return glyph(AG[a[0]]["c"],AG[a[0]]["d"],a[1])
  if k=="gd": return glyph("{{%s.c}}"%a[0],"{{%s.d}}"%a[0],a[1])
  if k=="id": return icon("{{%s}}"%a[0],a[1])
  if k=="app": return app(*a)
  if k=="tabs": return tabs(*a)
  if k=="bar": return bar(*a)
  if k=="head": return head(*a)
  if k=="sub": return sub(*a)
  if k=="sw": return SW%((a[0],)*5)
  if k=="fade": return fade(*a)
  if k=="you": return f'<p style="margin: 0; align-self: flex-end; max-width: 280px; background: #10212e; color: #fff; border-radius: 24px 24px 6px 24px; padding: 13px 17px; font-size: 17px; line-height: 1.35">{a[0]}</p>'
  if k=="did": return f'<div style="display: flex; align-items: center; gap: 10px; font-size: 15px; font-weight: 500; color: #4a5c69">{glyph(AG[a[0]]["c"],AG[a[0]]["d"],28)}{a[1]}</div>'
  if k=="chips": return '<div style="display: flex; flex-wrap: wrap; gap: 8px"><sc-for list="{{chips}}" as="c" hint-placeholder-count="2"><button type="button" onClick="{{c.go}}" style="min-height: 44px; border: 1.500px solid #7d8b94; border-radius: 22px; padding: 0 15px; background: #fff; color: #10212e; font: 600 15px Onest, sans-serif">{{c.n}}</button></sc-for></div>'
  raise Exception(k)
def build(f):
  s=open(f"{R}/src/{f}.html").read()
  title,rest=s.split("\n",1); body,js=(rest.split("\n===\n")+[""])[:2]
  for _ in range(2): body=re.sub(r"\[\[((?:(?!\[\[|\]\]).)+)\]\]",mac,body)
  used={k:IC[k] for k in IC if re.search(r"IC\.%s\b"%k,js)}
  pre=""
  if "AG." in js or "AG[" in js: pre+="const AG="+json.dumps(AG)+";\n"
  if used: pre+="const IC="+json.dumps(used)+";\n"
  if "sw(" in js: pre+="const sw=(on)=>({on,bg:on?'#10212e':'#8d999f',x:on?'translateX(22px)':'translateX(0)'});\n"
  js=js or "class Component extends DCLogic { renderVals() { return {}; } }"
  h=f'''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>{title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Onest:wght@400;500;600;700{'&family=Literata:wght@400;600' if f=='OpenBook' else ''}&display=swap">
<style>
body{{margin:0}}
a{{color:#1f4e78}}a:hover{{color:#10212e}}
button{{cursor:pointer}}
main>*{{flex-shrink:0}}
*{{scrollbar-width:none}}
*::-webkit-scrollbar{{display:none}}
button:focus-visible,a:focus-visible,input:focus-visible{{outline:3px solid #1560e8;outline-offset:2px}}
@media (prefers-reduced-motion: reduce){{*{{transition:none!important;animation:none!important}}}}
</style>
</helmet>
{body.strip()}
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{{"$preview":{{"width":{SIZE.get(f,(W,H))[0]},"height":{SIZE.get(f,(W,H))[1]}}}}}'>
{pre}{js.strip()}
</script>
</body>
</html>
'''
  open(f"{R}/screens/{f}.dc.html","w").write(h); print(f,len(h))
W,H=392,619
OW,OH=756,571
SIZE={"Blocks":(904,915)}
for f in ("OpenNow","OpenWhy","OpenBeside","OpenHouse","OpenBook"): SIZE[f]=(OW,OH)
for f in ("StandTalk","StandScope"): SIZE[f]=(OH,OW)
ROWS=[("folded","Folded: glance and answer",[("Main","Now"),("Reading","Reading, in place of Discover"),("House","House"),("Apps","All apps"),("Bar","One bar for apps and Pi")]),
("open","Open: work across the fold",[("OpenNow","Now, opened"),("OpenWhy","An answer, opened"),("OpenBeside","Beside any app"),("OpenHouse","House, opened")]),
("half","Half open: a book, a stand",[("OpenBook","Reading, held like a book"),("StandTalk","Standing up: talk it through"),("StandScope","Standing up: at the telescope")]),
("chat","Chat that builds its own interface",[("Ask","A plan you can run"),("Compare","A choice you can weigh"),("Slots","A calendar you can tap"),("Brief","A brief you can clear"),("Blocks","The blocks Pi builds with")]),
("always","Always on",[("Agents","What Pi did today"),("Always","Standing jobs"),("Job","One standing job")]),
("control","Control",[("Connections","One Pi, three roles"),("Grow","Teach it something new"),("Engine","Engine and keys"),("Tools","MCP servers"),("Server","One server, tool by tool"),("Skills","Skills"),("Widgets","Home Assistant widget setup")])]
def index():
  bd={};n={};order=[];y=0
  for i,t,items in ROWS:
    x=0;hh=0
    for f,ti in items:
      w,h=SIZE.get(f,(W,H))
      bd[f+".dc.html"]=dict(x=x,y=y,w=w,h=h,title=ti,radius=34,**({} if f=="Blocks" else dict(is_interactive=True))); order.append(f+".dc.html")
      x+=w+80;hh=max(hh,h)
    n[i]=dict(x=0,y=y-240,text=t,kind="title1",maxW=max(x-80,1500)); y+=hh+420
  json.dump({"v":3,"createdOnFiles":{"v":1,"at":"2026-12-22T18:00:00Z"},"title":"Agent launcher for Android","launch":{"view":"canvas"},"pages":[],"boards":bd,"order":order,"notes":n,"designSystems":[]},open(f"{R}/screens/canvas.json","w"),indent=1)
for f in sys.argv[1:] or [x[:-5] for x in os.listdir(R+"/src")]: build(f)
index()
