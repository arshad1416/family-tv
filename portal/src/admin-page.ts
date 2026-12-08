// Single-file admin UI, served by the Worker. No build step, no external requests.
// Layout: a dark rail (tabs under 900px) with Home, TVs, Households, Lines and Insights. Hash routes
// (#/, #/tvs, #/tvs/<id>, #/households, #/households/<id>, #/lines, #/insights) keep reload and back working.
import { DEFAULT_EXTRA_GUIDES, DEFAULT_LOCK_MESSAGE, MASK } from "./model";

export const ADMIN_PAGE = /* html */ `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light dark">
<title>Family TV</title>
<style>
:root{color-scheme:light dark;--bg:#F6F4EF;--surface:#fff;--sunken:#FAF8F4;--border:#E4DED3;--rowline:#EFEAE1;--ink:#1C1A17;--muted:#6B645A;--link:#9A3412;
--btn-bg:#1C1A17;--btn-ink:#fff;--btn2-border:#D9D2C5;--amber:#F59E0B;--focus:#1D4ED8;--rail:#1C1A17;--railon:#2E2A24;--railink:#D6CFC3;--railmuted:#B8B0A3;
--bad:#B91C1C;--warn:#B45309;--ok:#15803D;--dangerline:#F1C9C9;--scrim:rgba(28,26,23,.5);--shadow:0 12px 32px rgba(28,26,23,.12);
--bad-bg:#FDECEC;--bad-ink:#991B1B;--warn-bg:#FDF1DC;--warn-ink:#92400E;--ok-bg:#E7F4EC;--ok-ink:#166534;--info-bg:#E8EEF9;--info-ink:#1E40AF;--idle-bg:#EFEAE1;--idle-ink:#4A443B;
--callout:#FFF8EB;--calloutline:#F3DDB3;--bad-line:#F1C9C9;--ok-line:#BBE0C8}
@media (prefers-color-scheme:dark){:root{--bg:#14120F;--surface:#1F1C18;--sunken:#26221D;--border:#38332C;--rowline:#2D2924;--ink:#F2EEE7;--muted:#A8A093;--link:#FDBA74;
--btn-bg:#F2EEE7;--btn-ink:#1C1A17;--btn2-border:#524B41;--focus:#FBBF24;--rail:#1C1A17;--bad:#F87171;--warn:#FBBF24;--ok:#4ADE80;--dangerline:#6B2A2A;--scrim:rgba(0,0,0,.65);--shadow:0 12px 32px rgba(0,0,0,.5);
--bad-bg:#3B1818;--bad-ink:#FCA5A5;--warn-bg:#3A2A0E;--warn-ink:#FCD34D;--ok-bg:#12301F;--ok-ink:#86EFAC;--info-bg:#172544;--info-ink:#93C5FD;--idle-bg:#2D2924;--idle-ink:#D6CFC3;
--callout:#2B2415;--calloutline:#5A4820;--bad-line:#6B2A2A;--ok-line:#235A38}}
*{box-sizing:border-box}
html{-webkit-text-size-adjust:100%}
body{margin:0;font:15px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,"Helvetica Neue",sans-serif;background:var(--bg);color:var(--ink)}
a{color:var(--link)}a:hover{text-decoration:none}
h1,h2,h3,h4{margin:0}
button{font:inherit;color:inherit}
:focus-visible{outline:3px solid var(--focus);outline-offset:2px}
.skip{position:absolute;left:-999px;top:8px;background:var(--btn-bg);color:var(--btn-ink);padding:10px 14px;border-radius:10px;z-index:300}.skip:focus{left:8px}
[hidden]{display:none!important}
.muted{color:var(--muted)}.small{font-size:13px}.err{color:var(--bad)}.ok{color:var(--ok)}.warn{color:var(--warn)}.nowrap{white-space:nowrap}
.sr{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0);white-space:nowrap}

/* shell */
#rail{position:fixed;inset:0 auto 0 0;width:232px;background:var(--rail);color:#EDE8DF;padding:20px 14px;display:flex;flex-direction:column;gap:4px;z-index:20;border-right:1px solid #2E2A24}
.brand{display:flex;align-items:center;gap:10px;padding:4px 8px 20px;font-weight:700;font-size:16px;color:#EDE8DF}
.logo{width:30px;height:30px;border-radius:8px;background:#F59E0B;color:#1C1A17;display:flex;align-items:center;justify-content:center;flex:none}
.navlist{display:flex;flex-direction:column;gap:4px}
.nav{display:flex;align-items:center;gap:10px;min-height:44px;padding:0 12px;border-radius:10px;text-decoration:none;font-size:15px;font-weight:500;color:var(--railink)}
.nav:hover{background:#26221D}
.nav[aria-current=page]{background:var(--railon);color:#fff;font-weight:600}
#rail :focus-visible{outline-color:#FBBF24}
.nav .badge{margin-left:auto;background:#F59E0B;color:#1C1A17;font-size:12px;font-weight:700;border-radius:10px;padding:1px 8px}
.railfoot{margin-top:auto;border-top:1px solid #3A362F;padding:14px 8px 0;font-size:13px;color:var(--railmuted);display:flex;flex-direction:column;gap:6px}
.railfoot strong{color:#EDE8DF}
.linkbtn{background:none;border:0;padding:0;min-height:44px;text-align:left;color:var(--railmuted);font-size:13px;cursor:pointer;text-decoration:underline}
#topbar,#tabbar{display:none}
#app{margin-left:232px;padding:28px 36px 64px;min-height:100vh;outline:0}
.wrap{max-width:1180px}
body.signedout #rail,body.signedout #topbar,body.signedout #tabbar{display:none}
body.signedout #app{margin-left:0}

/* basics */
.card{background:var(--surface);border:1px solid var(--border);border-radius:14px}
.pad{padding:18px 20px}
.cardh{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:10px}
.cardh h2,.card>h2{font-size:17px}
.cardh .grow{margin-left:auto}
.stack{display:flex;flex-direction:column;gap:16px}
.row{display:flex;gap:10px;align-items:center;flex-wrap:wrap}
.pagehead{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:22px}
.pagehead h1{font-size:26px;font-weight:700}
.pagehead .sub{margin:4px 0 0;color:var(--muted);font-size:14px}
.pagehead .acts{margin-left:auto;display:flex;gap:8px;flex-wrap:wrap}
.btn{min-height:44px;padding:0 16px;border-radius:10px;border:1px solid var(--btn2-border);background:var(--surface);color:var(--ink);font-weight:600;font-size:14px;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;gap:8px;text-decoration:none;white-space:nowrap}
.btn:hover{background:var(--sunken)}
.btn.sm{min-height:40px;padding:0 14px}
.btn.primary{background:var(--btn-bg);border-color:var(--btn-bg);color:var(--btn-ink)}
.btn.primary:hover{opacity:.9;background:var(--btn-bg)}
.btn.danger{color:var(--bad);border-color:var(--dangerline)}
.btn.dangerfill{background:#B91C1C;border-color:#B91C1C;color:#fff}
.btn.dangerfill:hover{background:#991B1B}
.btn:disabled{opacity:.55;cursor:not-allowed}
.iconbtn{width:44px;height:44px;border-radius:10px;border:1px solid var(--border);background:var(--surface);display:inline-flex;align-items:center;justify-content:center;cursor:pointer;color:var(--ink);flex:none}
.textbtn{background:none;border:0;padding:0 4px;min-height:32px;color:var(--link);font-weight:600;font-size:13px;cursor:pointer;text-decoration:underline}
.chip{display:inline-block;font-size:12px;font-weight:700;border-radius:999px;padding:4px 10px;white-space:nowrap;text-align:center;line-height:1.3}
.chip.fixed{min-width:92px}
.c-bad{background:var(--bad-bg);color:var(--bad-ink)}.c-warn{background:var(--warn-bg);color:var(--warn-ink)}.c-ok{background:var(--ok-bg);color:var(--ok-ink)}.c-info{background:var(--info-bg);color:var(--info-ink)}.c-idle{background:var(--idle-bg);color:var(--idle-ink)}
.fl{display:block;font-size:13px;font-weight:600;color:var(--muted);margin:14px 0 5px}
.fl:first-child{margin-top:0}
input:not([type=checkbox]):not([type=radio]),select,textarea{font:inherit;min-height:44px;padding:9px 12px;border:1px solid var(--btn2-border);border-radius:10px;background:var(--surface);color:var(--ink);width:100%}
textarea{min-height:0}
input[type=checkbox],input[type=radio]{width:20px;height:20px;margin:0;flex:none;accent-color:var(--btn-bg)}
.chk{display:flex;gap:12px;align-items:flex-start;font-size:14px;margin:14px 0 0;min-height:32px;cursor:pointer}
.grid2{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px}
.hint{font-size:13px;color:var(--muted);margin:6px 0 0}
.list>*+*{border-top:1px solid var(--rowline)}
.empty{padding:28px 20px;text-align:center;color:var(--muted)}
.empty strong{display:block;color:var(--ink);font-size:16px;margin-bottom:4px}
details>summary{cursor:pointer;padding:6px 0}
pre{white-space:pre-wrap;word-break:break-word;font-size:12px;background:var(--sunken);padding:10px;border-radius:8px;max-height:320px;overflow:auto;margin:6px 0 0}
.errcard{border-color:var(--bad-line);background:var(--bad-bg)}
.errcard h2{color:var(--bad-ink);font-size:17px}
.errcard p{color:var(--bad-ink);margin:6px 0 14px}

/* home */
.stats{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:16px;margin-bottom:24px}
.stat{padding:18px 20px}
.stat .l{font-size:13px;color:var(--muted);font-weight:500}
.stat .v{font-size:30px;font-weight:700;margin-top:6px;font-variant-numeric:tabular-nums;line-height:1.15}
.stat .s{font-size:13px;margin-top:4px;font-weight:500}
.homegrid{display:grid;grid-template-columns:minmax(0,1fr) 340px;gap:24px;align-items:start}
.sidecol{display:flex;flex-direction:column;gap:24px;min-width:0}
.attn{display:flex;align-items:center;gap:14px;padding:14px 20px}
.attn .chip{flex:none;width:116px;overflow:hidden;text-overflow:ellipsis}
.attn .tx{flex:1;min-width:0}
.attn .t{font-size:15px;font-weight:600}
.attn .d{font-size:13px;color:var(--muted);margin-top:2px}
.playing{display:flex;align-items:center;gap:10px;padding:8px 0}
.dot{width:10px;height:10px;border-radius:50%;background:var(--ok);flex:none}.dot.off{background:#A8A093}.dot.on{background:var(--ok)}.dot.glow{animation:glow 2s ease-in-out infinite}.dot.watch{background:#22C55E;color:#22C55E}.dot.exp{background:#EF4444;color:#EF4444}.dot.soon{background:#F97316;color:#F97316}@keyframes glow{0%,100%{box-shadow:0 0 0 0 currentColor,0 0 4px 1px currentColor}50%{box-shadow:0 0 0 3px transparent,0 0 10px 3px currentColor}}@media (prefers-reduced-motion:reduce){.dot.glow{animation:none;box-shadow:0 0 6px 2px currentColor}}.tvdot{display:flex;align-items:center;gap:10px;padding:8px 0;border-top:1px solid var(--rowline)}.tvdot:first-of-type{border-top:0}.tvdot .ln{display:flex;align-items:center;gap:6px;font-size:12px;white-space:nowrap}.legend{display:flex;flex-wrap:wrap;gap:6px 14px;margin-top:10px;font-size:12px;color:var(--muted)}.legend span{display:flex;align-items:center;gap:6px}
.week{display:flex;align-items:flex-end;gap:8px;height:96px;margin-top:16px}
.week .c{flex:1;display:flex;flex-direction:column;align-items:center;gap:4px;height:100%;justify-content:flex-end}
.week i{display:block;width:100%;max-width:28px;border-radius:5px 5px 0 0;background:var(--amber)}
.week i.f{background:#DC2626;border-radius:3px}
.week span{font-size:11px;color:var(--muted)}

/* tvs */
.filters{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin-bottom:16px}
.fchip{min-height:40px;padding:0 14px;border-radius:999px;font-size:14px;font-weight:600;border:1px solid var(--btn2-border);background:var(--surface);color:var(--ink);cursor:pointer}
.fchip[aria-pressed=true]{background:var(--btn-bg);border-color:var(--btn-bg);color:var(--btn-ink)}
.search{margin-left:auto;position:relative;flex:0 1 260px;min-width:160px}
.search input{padding-left:38px}
.search svg{position:absolute;left:12px;top:50%;margin-top:-8px;color:var(--muted);pointer-events:none}
.tvrow{display:flex;align-items:center;gap:14px;padding:12px 18px;min-height:64px;text-decoration:none;color:var(--ink)}
.tvrow:hover{background:var(--sunken)}
.tvrow.on{background:var(--callout);box-shadow:inset 3px 0 0 var(--amber)}
.tvrow .tx{flex:1;min-width:0}
.tvrow .n{font-size:15px;font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.tvrow .m{font-size:13px;color:var(--muted);margin-top:2px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.tvrow .v{font-size:13px;color:var(--muted);white-space:nowrap}
.tvrow svg{color:var(--muted);flex:none}

/* drawer */
#scrim{position:fixed;inset:0;background:rgba(28,26,23,.25);z-index:40}
#drawer{position:fixed;top:0;right:0;bottom:0;width:480px;max-width:100%;background:var(--surface);border-left:1px solid var(--border);box-shadow:-12px 0 32px rgba(28,26,23,.12);overflow-y:auto;z-index:50;padding:24px 28px 40px;display:flex;flex-direction:column;gap:22px;outline:0}
.dhead{display:flex;align-items:flex-start;gap:12px}
.dhead h2{font-size:22px;display:inline}
.dchips{display:flex;gap:6px;margin-top:8px;flex-wrap:wrap}
.dmeta{margin:10px 0 0;font-size:14px;color:var(--muted)}
.callout{background:var(--callout);border:1px solid var(--calloutline);border-radius:12px;padding:16px}
.callout.k-bad{background:var(--bad-bg);border-color:var(--bad-line)}.callout.k-ok{background:var(--ok-bg);border-color:var(--ok-line)}
.callout .lh{font-size:13px;font-weight:700;color:var(--warn-ink)}
.callout.k-bad .lh{color:var(--bad-ink)}.callout.k-ok .lh{color:var(--ok-ink)}
.callout .lt{font-size:16px;font-weight:600;margin-top:6px}
.callout p{margin:6px 0 12px;font-size:14px}
.sugg{border-top:1px solid var(--calloutline);padding:12px 0 0;margin-top:12px;font-size:14px}
.sec h3{font-size:14px;color:var(--muted);font-weight:600;margin-bottom:10px}
.qa{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}
.qa button{min-height:44px;border-radius:10px;border:1px solid var(--border);background:var(--sunken);font-weight:500;font-size:14px;text-align:left;padding:0 14px;cursor:pointer}
.qa button:hover{border-color:var(--btn2-border)}
.qa .wide{grid-column:1/-1}
.move{display:flex;gap:8px;align-items:center;flex-wrap:wrap}.move select{flex:1 1 160px;width:auto}
.hist{display:flex;gap:12px;padding:9px 0;border-top:1px solid var(--rowline);font-size:14px;align-items:baseline}
.hist .w{width:96px;flex:none;color:var(--muted);font-size:13px}
.hist .x{flex:1;min-width:0}
.hist .r{font-weight:600;white-space:nowrap;text-align:right}
.rk-bad{color:var(--bad)}.rk-warn{color:var(--warn)}.rk-ok{color:var(--ok)}.rk-info{color:var(--muted)}.rk-idle{color:var(--muted)}
.dz{border-top:1px solid var(--rowline);padding-top:16px;display:flex;gap:8px;flex-wrap:wrap}

/* dialogs, menus, toasts */
.dscrim{position:fixed;inset:0;background:var(--scrim);display:flex;align-items:center;justify-content:center;z-index:100;padding:16px}
.dlg{background:var(--surface);border-radius:14px;max-width:480px;width:100%;max-height:calc(100vh - 32px);overflow:auto;padding:22px;box-shadow:var(--shadow);border:1px solid var(--border)}
.dlg.wide{max-width:600px}
.dlg h2{font-size:19px;margin-bottom:6px}
.dlgmsg{margin:6px 0 14px;font-size:14px;color:var(--muted)}
.dlgmsg strong{color:var(--ink)}
.dlgerr{margin:12px 0 0;color:var(--bad);font-size:14px;font-weight:600}
.dlgf{display:flex;gap:8px;justify-content:flex-end;margin-top:18px;flex-wrap:wrap}
.menu{position:fixed;z-index:90;background:var(--surface);border:1px solid var(--border);border-radius:12px;box-shadow:var(--shadow);padding:6px;min-width:200px}
.menu button{display:flex;width:100%;align-items:center;min-height:44px;padding:0 12px;border:0;background:none;border-radius:8px;font-size:15px;font-weight:500;cursor:pointer;text-align:left}
.menu button:hover{background:var(--sunken)}
#toasts{position:fixed;left:50%;transform:translateX(-50%);bottom:24px;z-index:120;display:flex;flex-direction:column;gap:8px;align-items:center;width:max-content;max-width:calc(100vw - 24px);pointer-events:none}
.toast{pointer-events:auto;display:flex;align-items:center;gap:12px;background:#1C1A17;color:#fff;border-radius:12px;padding:12px 16px;font-size:14px;font-weight:500;box-shadow:var(--shadow);border:1px solid #3A362F;max-width:100%}
.toast.t-error{background:#7F1D1D;border-color:#B91C1C}
.toast button{pointer-events:auto;min-width:44px;min-height:44px;margin:-8px -10px -8px 0;border:0;background:none;color:inherit;font-size:20px;cursor:pointer;border-radius:10px}

/* lines */
.lhead,.lrow2{display:grid;grid-template-columns:2fr 1.3fr 1.6fr 1.2fr 150px;gap:12px;align-items:center;padding:12px 20px}
.lhead{font-size:13px;color:var(--muted);font-weight:600}
.lrow2{border-top:1px solid var(--rowline)}
.lrow2 .n{font-size:15px;font-weight:600}
.lrow2 .u{font-size:13px;color:var(--muted);word-break:break-all}
.left{font-size:14px;font-weight:600;font-variant-numeric:tabular-nums}
.bar{height:6px;background:var(--rowline);border-radius:3px;margin-top:6px;overflow:hidden}
.bar i{display:block;height:100%;border-radius:3px;background:currentColor}
.lacts2{display:flex;gap:6px;justify-content:flex-end}
.over{color:var(--warn-ink);font-weight:600}
.lbl{display:none;font-size:12px;font-weight:600;color:var(--muted)}
.lengths{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;border:0;padding:0;margin:0}
.lengths legend{font-size:13px;font-weight:600;color:var(--muted);padding:0;margin-bottom:6px}
.len{display:flex;flex-direction:column;align-items:flex-start;gap:2px;padding:10px 12px;min-height:56px;border-radius:10px;border:1px solid var(--border);background:var(--surface);cursor:pointer;position:relative}
.len input{position:absolute;opacity:0;inset:0;width:100%;height:100%;margin:0;cursor:pointer}
.len:has(input:checked){border:2px solid var(--amber);background:var(--callout);padding:9px 11px}
.len:has(input:focus-visible){outline:3px solid var(--focus);outline-offset:2px}
.len b{font-size:15px}.len span{font-size:13px;color:var(--muted)}
.sumbox{margin-top:16px;background:var(--sunken);border-radius:10px;padding:12px 14px;font-size:14px;display:flex;flex-direction:column;gap:6px}
.sumbox div{display:flex;gap:10px}.sumbox strong{margin-left:auto}

/* insights */
.seg{display:flex;gap:6px;flex-wrap:wrap}
.tabs{display:flex;gap:4px;border-bottom:1px solid var(--border);margin-bottom:18px}
.tab{min-height:44px;padding:0 14px;border:0;border-bottom:3px solid transparent;background:none;font-weight:600;font-size:14px;color:var(--muted);cursor:pointer;margin-bottom:-1px}
.tab[aria-selected=true]{color:var(--ink);border-bottom-color:var(--amber)}
.chart{display:flex;align-items:flex-end;gap:2px;height:140px;padding-top:6px}
.chart .b{flex:1 1 0;min-width:2px;display:flex;flex-direction:column;justify-content:flex-end;height:100%}
.chart i{display:block;background:var(--amber)}.chart i.f{background:#DC2626}
.legend{display:flex;gap:16px;font-size:12px;color:var(--muted);margin-top:8px}
.legend b{display:inline-block;width:10px;height:10px;border-radius:2px;margin-right:6px;vertical-align:-1px}
table.tbl{width:100%;border-collapse:collapse}
.tbl th{font-size:13px;color:var(--muted);font-weight:600;text-align:left;padding:8px 10px}
.tbl td{padding:10px;border-top:1px solid var(--rowline);vertical-align:middle;text-align:left}
.tbl td.num,.tbl th.num{text-align:right;font-variant-numeric:tabular-nums}
.scroll{overflow-x:auto}
.grant{min-height:40px;min-width:92px;padding:0 12px;border-radius:999px;border:1px solid var(--btn2-border);background:var(--surface);font-weight:600;font-size:13px;cursor:pointer}
.grant[aria-pressed=true]{background:var(--ok-bg);border-color:var(--ok-line);color:var(--ok-ink)}

/* editor */
.crumb{margin-bottom:12px}
.ed .tabs .tab{padding:0 16px}
.sav{position:sticky;bottom:0;z-index:30;margin-top:20px}
.savebar{display:flex;align-items:center;gap:12px;flex-wrap:wrap;background:var(--surface);border:1px solid var(--btn2-border);border-radius:14px;padding:10px 14px;box-shadow:var(--shadow)}
.savebar .msg{font-weight:600;flex:1;min-width:140px}
.lrow{padding:14px 0;border-top:1px solid var(--rowline)}
.lrow:first-of-type{border-top:0}
.lfields{margin-top:10px}
.lacts{margin-left:auto;display:flex;gap:8px}
.addline{margin-top:14px;padding-top:16px;border-top:1px solid var(--border)}
.grip{cursor:grab;touch-action:none;user-select:none;padding:0 10px;min-height:44px;display:inline-flex;align-items:center;color:var(--muted);font-size:20px}
.cat{gap:6px;padding:4px 0;border-top:1px solid var(--rowline)}
.cat.dragging{opacity:.85;background:var(--sunken);position:relative;z-index:1}
.cat label{flex:1;display:flex;align-items:center;gap:10px;min-height:44px}
.hh{display:flex;align-items:center;gap:14px;padding:14px 20px;text-decoration:none;color:var(--ink)}
.hh:hover{background:var(--sunken)}
.hh .tx{flex:1;min-width:0}.hh .n{font-size:16px;font-weight:600}.hh .m{font-size:13px;color:var(--muted);margin-top:2px}
.hh svg{color:var(--muted);flex:none}
.danger-zone{border:1px solid var(--dangerline);border-radius:14px;padding:18px 20px}
.danger-zone h2{font-size:17px;color:var(--bad)}

@media (max-width:1100px){.homegrid{grid-template-columns:minmax(0,1fr)}.stats{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media (max-width:899px){
 #rail{display:none}
 #topbar{display:flex;position:fixed;top:0;left:0;right:0;height:56px;align-items:center;gap:10px;padding:0 12px 0 16px;background:#1C1A17;color:#fff;z-index:20}
 #topbar .logo{width:26px;height:26px;border-radius:7px}
 #topttl{font-size:18px;font-weight:700;margin-right:auto}
 #topbar .addm{width:44px;height:44px;border-radius:10px;border:0;background:#2E2A24;color:#fff;font-size:22px;cursor:pointer;display:flex;align-items:center;justify-content:center}
 #topbar :focus-visible{outline-color:#FBBF24}
 #tabbar{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));position:fixed;left:0;right:0;bottom:0;height:calc(64px + env(safe-area-inset-bottom));padding-bottom:env(safe-area-inset-bottom);background:var(--surface);border-top:1px solid var(--border);z-index:20}
 #tabbar a{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;text-decoration:none;font-size:12px;font-weight:600;color:var(--muted);min-height:44px}
 #tabbar a[aria-current=page]{color:var(--ink)}
 #tabbar a i{width:22px;height:4px;border-radius:2px;background:transparent}
 #tabbar a[aria-current=page] i{background:var(--amber)}
 #tabbar .badge{display:none}
 #app{margin-left:0;padding:72px 16px calc(88px + env(safe-area-inset-bottom))}
 .pagehead .addbtn{display:none}
 .pagehead h1{display:none}.pagehead{margin-bottom:16px}.pagehead .acts{margin-left:0;width:100%}
 .pagehead>div:first-child:empty{display:none}
 #drawer{width:100%;padding:16px 16px 40px;border-left:0}
 #scrim{display:none}
 .attn{flex-wrap:wrap;padding:14px}.attn .tx{flex:1 1 100%;order:3}.attn .act{order:4}
 .attn .chip{min-width:0}
 .tvrow{padding:10px 14px}.tvrow .v{display:none}
 .search{flex:1 1 100%;margin-left:0}
 #toasts{bottom:calc(76px + env(safe-area-inset-bottom))}
 .sav{bottom:calc(64px + env(safe-area-inset-bottom) + 8px)}
 .ed .tabs{display:grid;grid-template-columns:repeat(3,minmax(0,1fr))}
 .ed .tabs .tab{padding:0 6px}
 .savebar{flex-wrap:nowrap;gap:8px;padding:8px 10px}.savebar .msg{min-width:0;font-size:14px}.savebar .btn{min-height:40px;padding:0 12px}
 .lhead{display:none}
 .lrow2{display:flex;flex-direction:column;align-items:stretch;gap:10px;padding:16px;border-top:1px solid var(--rowline)}
 .lbl{display:block}
 .lacts2{justify-content:stretch}.lacts2 .btn{flex:1}
 table.rt thead{display:none}
 table.rt,table.rt tbody,table.rt tr,table.rt td{display:block;width:100%}
 table.rt tr{border-top:1px solid var(--rowline);padding:10px 0}
 table.rt td{border:0;padding:3px 0;display:flex;justify-content:space-between;gap:12px;text-align:right}
 table.rt td::before{content:attr(data-l);color:var(--muted);font-size:13px;text-align:left;flex:none}
 table.rt td.first{font-weight:600;text-align:left;justify-content:flex-start}table.rt td.first::before{display:none}
 .dlg{padding:18px}
 .hist .w{width:78px}
}
@media (max-width:420px){.stat .v{font-size:24px}.stat{padding:12px 14px}.stats{gap:10px}}
@media (prefers-reduced-motion:no-preference){.toast{animation:tin .18s ease-out}@keyframes tin{from{opacity:0;transform:translateY(8px)}}}
</style>
</head>
<body>
<a class="skip" href="#app">Skip to content</a>
<nav id="rail" aria-label="Main">
<div class="brand"><span class="logo"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><rect x="3" y="5" width="18" height="12" rx="2"></rect><path d="M8 21h8"></path></svg></span>FamilyTV</div>
<div class="navlist" id="railnav"></div>
<div class="railfoot"><div>Panel credits <strong id="credits">&mdash;</strong></div><button class="linkbtn" type="button" data-act="signout">Sign out</button></div>
</nav>
<header id="topbar"><span class="logo"></span><div id="topttl" role="heading" aria-level="1">Home</div><button class="addm" type="button" aria-label="Add" aria-haspopup="menu" data-act="add-menu">+</button></header>
<main id="app" tabindex="-1"></main>
<nav id="tabbar" aria-label="Main (tabs)"></nav>
<div id="drawer-root"></div>
<div id="menu-root"></div>
<div id="dlg-root"></div>
<div id="toasts" aria-live="polite"></div>
<script>
const $ = (s, el = document) => el.querySelector(s);
const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));

// h\`...\` builds markup. Every interpolated value is escaped unless it is itself markup (from h or raw).
class Html { constructor(s) { this.s = s; } toString() { return this.s; } }
const raw = (s) => new Html(String(s));
const part = (v) => v instanceof Html ? v.s : Array.isArray(v) ? v.map(part).join("") : v == null || v === false ? "" : esc(v);
const h = (strs, ...vals) => new Html(strs.reduce((out, s, i) => out + s + (i < vals.length ? part(vals[i]) : ""), ""));
const put = (el, html) => { if (el) el.innerHTML = Array.isArray(html) ? html.join("") : String(html); };

let token = null;
try { token = localStorage.getItem("ftv_admin"); } catch {}
// The page on screen, the data the pages share, and the guards that keep a late response off a newer page.
let route = { name: "home" }, pageShown = "", guard = null;
let verdicts = {}, profiles = [], devices = [], linesData = null, panelInfo = null, addonsData = null;
// Only the newest navigation or refresh may update the shared app container.
let renderVersion = 0;
const DAY = 86400000;
const ACTS = {};
const DEFAULT_GUIDES = ${JSON.stringify(DEFAULT_EXTRA_GUIDES)};
const MASK = ${JSON.stringify(MASK)};
const DEFAULT_LOCK = ${JSON.stringify(DEFAULT_LOCK_MESSAGE)};
const stale = (v, name) => v !== renderVersion || route.name !== name || !token;

async function api(path, opts = {}) {
  const res = await fetch(path, { ...opts, headers: { "content-type": "application/json", authorization: "Bearer " + token, ...(opts.headers || {}) } });
  // Forget the rejected token so render()'s error handler leaves the sign-in form on screen.
  if (res.status === 401) {
    token = null;
    try { localStorage.removeItem("ftv_admin"); } catch {}
    askToken("That token didn't work. Check it and try again.");
    throw new Error("Sign in again");
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || res.statusText);
  return data;
}

// Runs an action from a click; anything that goes wrong shows as a message instead of vanishing.
async function run(fn) {
  try { await fn(); } catch (e) { if (token) toast((e && e.message) || "Something went wrong", "error"); }
}

function setSignedOut(on) { const b = document.body; if (b && b.classList) b.classList.toggle("signedout", on); }

function askToken(message) {
  setSignedOut(true);
  if (typeof closeDrawer === "function") closeDrawer(true);
  put($("#app"), h\`<div class="card pad" style="max-width:420px;margin:12vh auto 0"><h1 style="font-size:22px;margin-bottom:12px">Family TV admin</h1>\${message ? h\`<p class="err" role="alert">\${message}</p>\` : ""}
    <label class="fl" for="tok">Admin token</label><input id="tok" type="password" autocomplete="current-password"><p><button class="btn primary" id="go" type="button">Continue</button></p></div>\`);
  const go = () => { token = $("#tok").value.trim(); if (!token) return; try { localStorage.setItem("ftv_admin", token); } catch {} handleRoute(true); };
  $("#go").onclick = go;
  $("#tok").onkeydown = (e) => { if (e.key === "Enter") go(); };
  $("#tok").focus();
}

// ---------- small formatting helpers ----------

const plural = (n, w) => n + " " + w + (n === 1 ? "" : "s");
const ago = (t) => { if (!t) return "never"; const s = (Date.now() - t) / 1000; if (s < 90) return "just now"; if (s < 3600) return Math.round(s / 60) + " min ago"; if (s < 86400) return Math.round(s / 3600) + " h ago"; return Math.round(s / 86400) + " d ago"; };
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const fmtDay = (t) => { const d = new Date(t); return MONTHS[d.getMonth()] + " " + d.getDate() + (d.getFullYear() !== new Date().getFullYear() ? ", " + d.getFullYear() : ""); };
const fmtClock = (t) => new Date(t).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
const fmtWhen = (t) => (new Date(t).toDateString() === new Date().toDateString() ? "Today " : fmtDay(t) + ", ") + fmtClock(t);
const dayKey = (t) => { const d = new Date(t); return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0"); };
const firstLine = (s, n = 120) => String(s ?? "").split("\\n")[0].slice(0, n);

// ---------- chips and icons ----------

const chip = (kind, text, fixed) => h\`<span class="chip c-\${kind}\${fixed ? " fixed" : ""}">\${text}</span>\`;
const sevKind = (s) => (s == null ? "warn" : s >= 3 ? "bad" : s >= 1 ? "warn" : "ok");
const ICONS = {
  home: '<path d="M3 11l9-8 9 8"></path><path d="M5 10v10h14V10"></path>',
  tvs: '<rect x="3" y="5" width="18" height="12" rx="2"></rect><path d="M8 21h8"></path>',
  house: '<path d="M4 20V9l8-5 8 5v11"></path><path d="M9 20v-6h6v6"></path>',
  lines: '<path d="M4 7h16M4 12h16M4 17h10"></path>',
  insights: '<path d="M5 20V10M12 20V4M19 20v-7"></path>',
  chevron: '<path d="m9 6 6 6-6 6"></path>',
  close: '<path d="M6 6l12 12M18 6 6 18"></path>',
  search: '<circle cx="11" cy="11" r="7"></circle><path d="m20 20-3.5-3.5"></path>',
  check: '<path d="M5 12l5 5 9-10"></path>',
};
const icon = (name, size = 18) => raw('<svg width="' + size + '" height="' + size + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + ICONS[name] + "</svg>");

// ---------- toasts ----------

function toast(message, kind = "ok") {
  const host = $("#toasts");
  if (!host) return;
  const el = document.createElement("div");
  el.className = "toast t-" + kind;
  el.setAttribute("role", kind === "error" ? "alert" : "status");
  const text = document.createElement("span");
  text.textContent = message;
  el.appendChild(text);
  // Successes go by themselves; an error stays until it is closed.
  if (kind === "error") {
    const x = document.createElement("button");
    x.type = "button"; x.textContent = "×"; x.setAttribute("aria-label", "Close message");
    x.onclick = () => el.remove();
    el.appendChild(x);
  } else setTimeout(() => el.remove(), 4000);
  host.appendChild(el);
}

// ---------- dialogs ----------

let dlg = null;
const dialogOpen = () => !!dlg;
// One dialog at a time. Resolves { value } when confirmed (value is what onSubmit returned), or null when dismissed.
async function dialog(o) {
  while (dlg) await dlg.done;
  const root = $("#dlg-root");
  if (!root) return null;
  let finish;
  const done = new Promise((r) => (finish = r));
  const state = (dlg = { done, finish, busy: false, prev: document.activeElement });
  put(root, h\`<div class="dscrim" data-dlg-scrim><div class="dlg\${o.wide ? " wide" : ""}" role="\${o.danger ? "alertdialog" : "dialog"}" aria-modal="true" aria-labelledby="dlg-title">
    <form id="dlg-form" novalidate><h2 id="dlg-title">\${o.title}</h2>\${o.body || ""}<p class="dlgerr" id="dlg-err" role="alert" hidden></p>
    <div class="dlgf">\${o.hideCancel ? "" : h\`<button type="button" class="btn" data-dlg="cancel">\${o.cancel || "Cancel"}</button>\`}<button type="submit" class="btn \${o.danger ? "dangerfill" : "primary"}" id="dlg-ok">\${o.confirm || "OK"}</button></div></form></div></div>\`);
  const form = $("#dlg-form"), err = $("#dlg-err"), ok = $("#dlg-ok");
  state.close = (result) => { put(root, ""); const p = state.prev; dlg = null; if (p && p.focus && p.isConnected !== false) p.focus(); finish(result); };
  const setBusy = (b) => { state.busy = b; ok.disabled = b; };
  form.onsubmit = async (e) => {
    e.preventDefault();
    if (state.busy) return;
    err.hidden = true; setBusy(true);
    try {
      const value = o.onSubmit ? await o.onSubmit(form) : true;
      if (value === false) setBusy(false); else state.close({ value });
    } catch (ex) {
      if (!dlg) return;
      err.textContent = (ex && ex.message) || "Something went wrong"; err.hidden = false; setBusy(false);
    }
  };
  if (o.onOpen) o.onOpen(form);
  const first = form.querySelector("[data-autofocus]") || form.querySelector("input:not([type=hidden]),select,textarea") || ok;
  first.focus();
  return done;
}
const cancelDialog = () => { if (dlg && !dlg.busy) dlg.close(null); };
async function confirmDialog({ title, message, confirm = "Confirm", danger = false }) {
  return !!(await dialog({ title, confirm, danger, body: h\`<p class="dlgmsg">\${message}</p>\` }));
}
async function promptDialog({ title, message, label, value = "", multiline = false, confirm = "OK", required = true }) {
  const r = await dialog({
    title, confirm,
    body: h\`\${message ? h\`<p class="dlgmsg">\${message}</p>\` : ""}<label class="fl" for="dlg-in">\${label}</label>\${multiline ? h\`<textarea id="dlg-in" rows="4" data-autofocus>\${value}</textarea>\` : h\`<input id="dlg-in" value="\${value}" data-autofocus>\`}\`,
    onSubmit: (f) => { const v = f.querySelector("#dlg-in").value.trim(); if (required && !v) throw new Error("Type something first."); return v; },
  });
  return r ? r.value : null;
}

// ---------- the + Add menu ----------

let menuOpen = false;
function closeMenu() { if (!menuOpen) return; menuOpen = false; put($("#menu-root"), ""); document.querySelectorAll("[data-act=add-menu]").forEach((b) => b.setAttribute("aria-expanded", "false")); }
function openMenu(btn) {
  const r = btn.getBoundingClientRect();
  menuOpen = true;
  btn.setAttribute("aria-expanded", "true");
  put($("#menu-root"), h\`<div class="menu" role="menu" aria-label="Add" style="top:\${Math.round(r.bottom + 6)}px;right:\${Math.max(8, Math.round(innerWidth - r.right))}px">
    <button type="button" role="menuitem" data-act="add-pair">Pair a TV</button><button type="button" role="menuitem" data-act="add-household">New household</button><button type="button" role="menuitem" data-act="add-line">New line</button></div>\`);
  const first = $("#menu-root button");
  if (first) first.focus();
}

// ---------- page chrome ----------

const NAV = [["home", "Home", "#/", "Home"], ["tvs", "TVs", "#/tvs", "TVs"], ["households", "Households", "#/households", "Homes"], ["lines", "Lines", "#/lines", "Lines"], ["insights", "Insights", "#/insights", "Insights"]];
let attnCount = 0;
function renderNav() {
  const cur = (k) => (route.name === k ? raw(' aria-current="page"') : "");
  put($("#railnav"), NAV.map(([k, label, href]) => h\`<a class="nav" href="\${href}" data-nav="\${k}"\${cur(k)}>\${icon(k === "households" ? "house" : k)}<span>\${label}</span>\${k === "home" && attnCount ? h\`<span class="badge" aria-label="\${attnCount} need you">\${attnCount}</span>\` : ""}</a>\`));
  put($("#tabbar"), NAV.map(([k, label, href, short]) => h\`<a href="\${href}" data-nav="\${k}" aria-label="\${label}"\${cur(k)}><i></i>\${icon(k === "households" ? "house" : k, 22)}<span>\${short}</span></a>\`));
}
function setTitle(t) { const el = $("#topttl"); if (el) el.textContent = t; document.title = t + " · Family TV"; }
function setCredits(panel) { const el = $("#credits"); if (el) el.textContent = panel && panel.reseller ? String(panel.reseller.credits) : "—"; }
const addButton = (primary) => h\`<button type="button" class="btn addbtn\${primary ? " primary" : ""}" data-act="add-menu" aria-haspopup="menu" aria-expanded="false">+ Add</button>\`;
function pageHead(title, sub, actions, primaryAdd = true) {
  setTitle(title);
  return h\`<header class="pagehead"><div><h1>\${title}</h1>\${sub ? h\`<p class="sub">\${sub}</p>\` : ""}</div><div class="acts">\${actions || ""}\${addButton(primaryAdd)}</div></header>\`;
}
const loadingCard = (text = "Loading…") => h\`<div class="card pad muted" role="status">\${text}</div>\`;
function showError(e, retry) {
  put($("#app"), h\`<div class="card pad errcard" role="alert"><h2>Couldn't load this page</h2><p>\${(e && e.message) || "Something went wrong."}</p><button type="button" class="btn" data-act="retry">Retry</button></div>\`);
  ACTS.retry = () => retry();
}

// ---------- routing ----------

function parseHash() {
  const hash = location.hash || "";
  const pair = hash.match(/pair=([A-Z0-9]{6})/i);
  let parts = [];
  try { parts = hash.replace(/^#\\/?/, "").split("/").filter(Boolean).map(decodeURIComponent); } catch {}
  const name = pair ? "tvs" : ["tvs", "households", "lines", "insights"].includes(parts[0]) ? parts[0] : "home";
  return { name, id: pair ? null : parts[1] || null, pair: pair ? pair[1].toUpperCase() : null };
}
let currentHash = "#/";
function go(path) {
  const target = "#" + path;
  if (location.hash === target) return handleRoute();
  location.hash = target;
}
// Leaving the household editor with unsaved changes asks first; saying no puts the address back.
async function handleRoute(force) {
  if (!token) return askToken();
  const next = parseHash();
  const leaving = route.name === "households" && route.id && (next.name !== "households" || next.id !== route.id);
  if (!force && leaving && guard && guard()) {
    const ok = await confirmDialog({ title: "Leave without saving?", message: "This household has changes that are not saved. They are lost if you leave.", confirm: "Discard changes", danger: true });
    if (!ok) { try { history.replaceState(null, "", currentHash); } catch {} return; }
  }
  if (leaving) guard = null;
  setSignedOut(false);
  currentHash = location.hash || "#/";
  const prev = route;
  route = next;
  if (next.pair) {
    try { history.replaceState(null, "", "#/tvs"); } catch {}
    currentHash = "#/tvs";
    await render();
    return openPairDialog(next.pair);
  }
  // Opening or closing a TV's drawer leaves the list underneath as it is.
  if (next.name === "tvs" && prev.name === "tvs" && pageShown === "tvs") { syncDrawer(); return; }
  closeDrawer(true);
  menuOpen && closeMenu();
  return render();
}

async function render() {
  const version = ++renderVersion;
  if (!token) return askToken();
  setSignedOut(false);
  renderNav();
  try {
    if (!Object.keys(verdicts).length) verdicts = await api("/api/admin/verdicts");
    if (version !== renderVersion || !token) return;
    await PAGES[route.name](version);
  } catch (e) { if (token && version === renderVersion) showError(e, render); }
}
const PAGES = { home: (v) => pageHome(v), tvs: (v) => pageTvs(v), households: (v) => pageHouseholds(v), lines: (v) => pageLines(v), insights: (v) => pageInsights(v) };

async function refreshCredits() {
  try { panelInfo = await api("/api/admin/panel"); setCredits(panelInfo); } catch {}
}

// ---------- TVs: what each TV is doing ----------

// Which app the TV runs, so two TVs with one name (the Kotlin and Rust apps) are told apart.
// TVs say so themselves; older builds are known by their version line.
function appName(d) {
  const app = d.status && typeof d.status.app === "string" ? d.status.app.toLowerCase() : "";
  if (app === "kotlin" || app === "rust" || app === "apple") return app[0].toUpperCase() + app.slice(1);
  if (d.status && d.status.platform) return "Apple";
  const ver = String(d.app_version || "");
  return ver.startsWith("0.2.") ? "Kotlin" : ver.startsWith("0.1.") ? "Rust" : "app";
}

// The TV's last check, while it still says something: not after 6 hours, and not once the TV is
// playing again after a check that found a problem.
function currentCheck(d) {
  const v = d.last_verdict ? verdicts[d.last_verdict] : null;
  if (!v || !d.last_verdict_at || Date.now() - d.last_verdict_at > 6 * 3600 * 1000) return null;
  if (v.severity > 0 && d.status && d.status.playing) return null;
  return v;
}

// How the TV's last refresh used the extra guides; unmatched thin channels are candidates for a pin.
function guideLine(g) {
  if (!g) return "";
  // Stored telemetry predates validation too: never treat device-supplied counts as markup.
  const count = (v) => typeof v === "number" && Number.isSafeInteger(v) && v >= 0 ? Math.min(v, 1000000000) : 0;
  const linked = Object.values(g.linked || {}).reduce((a, b) => Math.min(a + count(b), 1000000000), 0);
  const textList = (v) => Array.isArray(v) ? v.filter((s) => typeof s === "string").slice(0, 100).map((s) => s.slice(0, 1000)) : [];
  const errors = textList(g.errors);
  const why = errors.length ? '<details class="muted"><summary>Why</summary>' + esc(errors.join("; ")) + "</details>" : "";
  // No extra guide loaded: every channel would read as "no match", which says nothing.
  if (errors.length && !linked && !count(g.switched)) return '<div class="small muted">Extra guide unavailable' + why + "</div>";
  const unmatchedCount = count(g.unmatchedCount);
  let html = '<div class="small">Guide: ' + count(g.switched) + " of " + count(g.thin) + " thin channels now use an extra guide; " +
    linked + " channels linked in all";
  const unmatched = textList(g.unmatched);
  if (unmatchedCount) html += '<details><summary>' + unmatchedCount + " thin channels with no match (pin them in the household's Guide section)</summary>" + esc(unmatched.join(", ")) +
    (unmatchedCount > unmatched.length ? " …" : "") + "</details>";
  if (errors.length) html += '<div class="muted">Some extra guides did not load' + why + "</div>";
  return html + "</div>";
}

const isOnline = (d) => !!d.last_seen && Date.now() - d.last_seen < 3 * 60 * 1000;

// Everything the lists need to know about one TV, worst news first (rank).
function tvInfo(d) {
  const now = Date.now(), st = d.status && typeof d.status === "object" ? d.status : {};
  const online = isOnline(d), seen = d.last_seen || d.created_at || now;
  const offlineDays = online ? 0 : Math.floor((now - seen) / DAY);
  const crashAt = st.lastCrash && typeof st.lastCrash.at === "number" ? st.lastCrash.at : 0;
  const crashed = !!crashAt && now - crashAt < 3 * DAY;
  const check = currentCheck(d);
  const failing = !!check && check.severity >= 2;
  const locked = !!d.lock_message;
  const playing = online && st.playing && typeof st.playing === "object" ? st.playing : null;
  let kind = "idle", label = online ? "Online" : "Offline", rank = 10, what = online ? "idle" : "last seen " + ago(d.last_seen);
  if (crashed) { kind = "bad"; label = "Crashed"; rank = 90; what = "crashed " + fmtWhen(crashAt); }
  else if (failing) { kind = check.severity >= 3 ? "bad" : "warn"; label = "Check failed"; rank = check.severity >= 3 ? 85 : 70; what = check.label; }
  else if (!online && offlineDays >= 1) { kind = "warn"; label = "Offline " + offlineDays + " d"; rank = 60; what = "last seen " + (d.last_seen ? fmtDay(d.last_seen) : "never"); }
  else if (playing) { kind = "ok"; label = "Watching"; rank = 30; what = String(playing.title || "something") + (typeof playing.since === "number" && playing.since > 0 ? " since " + fmtClock(playing.since) : ""); }
  else if (locked) { kind = "info"; label = "Locked"; rank = 20; what = "locked"; }
  return { d, online, offlineDays, crashed, crashAt, check, failing, locked, playing, kind, label, rank, what, problem: rank >= 60 };
}

const verNum = (v) => (String(v || "").match(/\\d+/g) || []).map(Number);
function verLess(a, b) {
  const x = verNum(a), y = verNum(b);
  for (let i = 0; i < Math.max(x.length, y.length); i++) { const p = x[i] || 0, q = y[i] || 0; if (p !== q) return p < q; }
  return false;
}

// The newest version any TV reports for each app: what the others are measured against.
function latestVersions() {
  const best = {};
  for (const d of devices) { const a = appName(d); if (d.app_version && (!best[a] || verLess(best[a], d.app_version))) best[a] = d.app_version; }
  return best;
}

let tvFilter = "all", tvQuery = "";
const FILTERS = [["all", "All", () => true], ["problems", "Problems", (i) => i.problem], ["offline", "Offline", (i) => !i.online], ["watching", "Watching", (i) => !!i.playing], ["locked", "Locked", (i) => i.locked]];

function tvRows(infos) {
  const q = tvQuery.trim().toLowerCase();
  const f = FILTERS.find((x) => x[0] === tvFilter) || FILTERS[0];
  return infos.filter(f[2]).filter((i) => !q || [i.d.nickname, i.d.profile_name, i.d.model, i.d.manufacturer].some((s) => String(s || "").toLowerCase().includes(q)))
    .sort((a, b) => b.rank - a.rank || String(a.d.nickname).localeCompare(String(b.d.nickname)));
}

function tvListHtml() {
  const infos = devices.map(tvInfo), rows = tvRows(infos);
  if (!devices.length) return h\`<div class="empty"><strong>No TVs yet</strong>Open Family TV on a TV, then pair it with the code it shows.<p><button type="button" class="btn primary" data-act="add-pair">Pair a TV</button></p></div>\`;
  if (!rows.length) return h\`<div class="empty"><strong>No TVs match</strong>Try another filter or search.</div>\`;
  return h\`<div class="list">\${rows.map((i) => h\`<a class="tvrow\${drawerState && drawerState.id === i.d.id ? " on" : ""}" href="#/tvs/\${i.d.id}" aria-label="\${i.d.nickname}, \${i.label}">\${chip(i.kind, i.label, true)}<div class="tx"><div class="n">\${i.d.nickname}</div>
    <div class="m">\${i.d.profile_name || "No household"} · \${i.what}\${i.locked && i.kind !== "info" ? " · locked" : ""}</div></div><span class="v">\${appName(i.d) === "app" ? "" : appName(i.d) + " "}\${i.d.app_version || ""}</span>\${icon("chevron", 16)}</a>\`)}</div>\`;
}
function tvFiltersHtml() {
  const infos = devices.map(tvInfo);
  return FILTERS.map(([k, label, fn]) => h\`<button type="button" class="fchip" data-act="tv-filter" data-k="\${k}" aria-pressed="\${String(tvFilter === k)}">\${label} \${infos.filter(fn).length}</button>\`);
}
// Redraws the list and the counts in place; the search box and an open drawer are not touched.
function patchTvs() {
  const list = $("#tvlist"), f = $("#tvfilters"), sub = $("#tvsub");
  if (!list) return;
  put(list, tvListHtml()); put(f, tvFiltersHtml());
  if (sub) sub.textContent = devices.length + " TVs · " + devices.filter(isOnline).length + " online";
}

async function pageTvs(version) {
  put($("#app"), h\`\${pageHead("TVs", "", "")}\${loadingCard()}\`);
  const [d, p] = await Promise.all([api("/api/admin/devices"), api("/api/admin/profiles")]);
  if (stale(version, "tvs")) return;
  devices = d.devices || []; profiles = p.profiles || [];
  put($("#app"), h\`<div class="wrap">\${pageHead("TVs", raw('<span id="tvsub">' + esc(devices.length + " TVs · " + devices.filter(isOnline).length + " online") + "</span>"), h\`<button type="button" class="btn primary" data-act="add-pair">Pair a TV</button>\`, false)}
    <div class="filters" role="group" aria-label="Filter"><span id="tvfilters" class="row">\${tvFiltersHtml()}</span>
      <div class="search"><label class="sr" for="tvq">Search TVs</label>\${icon("search", 16)}<input id="tvq" type="search" placeholder="Find a TV or household" value="\${tvQuery}" autocomplete="off"></div></div>
    <div class="card" id="tvlist" style="overflow:hidden">\${tvListHtml()}</div></div>\`);
  pageShown = "tvs";
  syncDrawer();
}

Object.assign(ACTS, {
  "tv-filter": (t) => { tvFilter = t.dataset.k; patchTvs(); },
});

// ---------- the drawer ----------

let drawerState = null;
const CMD_NAMES = { refresh: "Reload channels", diagnose: "Run check", clear_cache: "Clear cache", restart: "Restart app", message: "Show a message", update: "Update app", uninstall: "Uninstall app" };
const cmdName = (t) => CMD_NAMES[t] || String(t);

// How a command stands, from what the portal knows: queued, delivered, then done or failed.
function commandInfo(c) {
  if (!c.acked_at) {
    if (!c.delivered_at) return Date.now() - c.created_at > 10 * 60 * 1000 ? { text: "Queued, TV not picking it up", kind: "warn" } : { text: "Queued", kind: "idle" };
    return { text: "Delivered", kind: "info" };
  }
  let r = null;
  try { r = JSON.parse(c.result); } catch {}
  if (r && r.error) return { text: "Failed: " + String(r.error).slice(0, 80), kind: "bad" };
  return { text: c.type === "uninstall" ? "Prompt shown" : "Done", kind: "ok" };
}

const drawerDevice = () => drawerState && devices.find((x) => x.id === drawerState.id);
function lineOfDevice(d) {
  const ls = ((linesData && linesData.lines) || []).filter((l) => (l.profiles || []).some((p) => p.id === d.profile_id));
  return ls.sort((a, b) => (a.daysLeft ?? 1e9) - (b.daysLeft ?? 1e9))[0] || null;
}

function drawerHead(d) {
  const i = tvInfo(d), l = lineOfDevice(d);
  const lineBit = l ? h\` · Line <a href="#/lines">\${l.username}</a>\${l.daysLeft == null ? "" : l.daysLeft < 0 ? h\`, <span class="rk-bad">expired \${plural(-l.daysLeft, "day")} ago</span>\` : h\`, \${plural(l.daysLeft, "day")} left\`}\` : "";
  return h\`<div class="dhead"><div style="flex:1;min-width:0"><h2 id="dr-title">\${d.nickname}</h2> <button type="button" class="textbtn" data-act="rename-tv" aria-label="Rename \${d.nickname}">Rename</button>
    <div class="dchips">\${i.kind !== "idle" ? chip(i.kind, i.label) : ""}\${chip(i.online ? "ok" : "idle", i.online ? "Online" : "Offline")}\${i.locked && i.kind !== "info" ? chip("info", "Locked") : ""}\${i.playing && i.kind !== "ok" ? chip("ok", "Watching") : ""}</div>
    <p class="dmeta">\${d.profile_id ? h\`Household <a href="#/households/\${d.profile_id}">\${d.profile_name || "household"}</a>\` : "No household"}\${lineBit} · \${[d.manufacturer, d.model].filter(Boolean).join(" ") || "Unknown model"} · \${appName(d)} \${d.app_version || ""} · seen \${ago(d.last_seen)}</p></div>
    <button type="button" class="iconbtn" data-act="close-drawer" aria-label="Close">\${icon("close")}</button></div>\`;
}

function drawerCheck(d, det) {
  if (!det) return h\`<section class="callout k-ok"><div class="lh">Latest check</div><p>Loading…</p></section>\`;
  const latest = det.diagnostics && det.diagnostics[0];
  if (!latest) return h\`<section class="callout"><div class="lh">Latest check</div><p>No checks yet. Run one; the TV answers within a minute while it is on.</p><button type="button" class="btn primary sm" data-act="cmd" data-cmd="diagnose">Run check</button></section>\`;
  const kind = sevKind(latest.severity ?? 2);
  const sugg = det.suggestions || [];
  return h\`<section class="callout k-\${kind}" aria-label="Latest check"><div class="lh">Latest check · \${ago(latest.created_at)}</div><div class="lt">\${latest.label}</div>
    <p>\${latest.advice}\${latest.report && latest.report.summary ? h\` <span class="muted">\${latest.report.summary}</span>\` : ""}</p>
    \${sugg.map((s, i) => h\`<div class="sugg"><strong>\${s.title}</strong><div>\${s.detail}</div>\${s.action ? h\`<p style="margin:8px 0 0"><button type="button" class="btn sm" data-act="apply-fix" data-i="\${i}">\${s.action.label}</button></p>\` : ""}</div>\`)}
    <div class="row" style="margin-top:12px"><button type="button" class="btn primary sm" data-act="cmd" data-cmd="diagnose">Run check again</button></div>
    <details style="margin-top:10px"><summary class="small">Full report</summary><pre>\${JSON.stringify(latest.report, null, 2)}</pre></details></section>\`;
}

function drawerProblems(d) {
  const st = d.status && typeof d.status === "object" ? d.status : {}, bits = [];
  if (st.lastCrash && st.lastCrash.at) bits.push(h\`<details\${tvInfo(d).crashed ? raw(" open") : ""}><summary><strong class="\${tvInfo(d).crashed ? "rk-bad" : ""}">Crashed \${fmtWhen(st.lastCrash.at)}</strong></summary><pre>\${String(st.lastCrash.trace || "")}</pre></details>\`);
  if (st.lastError) bits.push(h\`<div class="rk-bad">Last error: \${st.lastError}</div>\`);
  if (st.lastRefreshError) bits.push(h\`<div class="rk-warn">Last reload failed: \${st.lastRefreshError}</div>\`);
  return bits.length ? h\`<section class="sec"><h3>Reported by the TV</h3><div class="small stack" style="gap:8px">\${bits}</div></section>\` : "";
}

function drawerActions(d) {
  const opts = profiles.map((x) => h\`<option value="\${x.id}"\${x.id === d.profile_id ? raw(" selected") : ""}>\${x.name}</option>\`);
  const b = (cmd) => h\`<button type="button" data-act="cmd" data-cmd="\${cmd}">\${cmdName(cmd)}</button>\`;
  return h\`<section class="sec"><h3>Quick actions</h3><div class="qa">\${["diagnose", "refresh", "clear_cache", "restart", "update", "message", "uninstall"].map(b)}
    <div class="wide move"><label class="sr" for="mv">Move to household</label><select id="mv">\${opts}</select><button type="button" class="btn sm" data-act="move-tv" id="mvgo" disabled>Move to household</button></div></div></section>\`;
}

function drawerHistory(d, det) {
  if (!det) return h\`<section class="sec"><h3>History</h3><p class="muted small">Loading…</p></section>\`;
  const items = [];
  for (const r of det.diagnostics || []) items.push({ at: r.created_at, what: "Check", result: r.label, kind: sevKind(r.severity ?? 2) });
  for (const c of det.commands || []) { const s = commandInfo(c); items.push({ at: c.created_at, what: cmdName(c.type), result: s.text, kind: s.kind }); }
  items.sort((a, b) => b.at - a.at);
  const shown = drawerState.allHistory ? items : items.slice(0, 8);
  return h\`<section class="sec"><h3>History</h3>\${shown.length ? shown.map((x) => h\`<div class="hist"><span class="w">\${fmtWhen(x.at)}</span><span class="x">\${x.what}</span><span class="r rk-\${x.kind}">\${x.result}</span></div>\`) : h\`<p class="muted small">Nothing yet.</p>\`}
    \${items.length > 8 && !drawerState.allHistory ? h\`<button type="button" class="textbtn" data-act="more-history">Show all \${items.length}</button>\` : ""}</section>\`;
}

function drawerGuide(d) {
  const g = guideLine(d.status && d.status.guide);
  return h\`<section class="sec"><h3>Guide matching</h3>\${g ? raw(g) : h\`<p class="muted small">This TV hasn't reported how it matched the extra guides yet.</p>\`}</section>\`;
}

function drawerDanger(d) {
  return h\`<section class="sec dz"><button type="button" class="btn sm" data-act="lock-tv">\${d.lock_message ? "Unlock this TV" : "Lock this TV"}</button><button type="button" class="btn sm danger" data-act="remove-tv">Remove TV</button></section>\`;
}

// The parts that change while a command is under way; the actions and the move selector stay as they are.
function paintDrawerData() {
  const d = drawerDevice();
  if (!d || !drawerState) return;
  put($("#dr-head"), drawerHead(d));
  put($("#dr-check"), drawerCheck(d, drawerState.detail));
  put($("#dr-problems"), drawerProblems(d));
  put($("#dr-history"), drawerHistory(d, drawerState.detail));
  put($("#dr-guide"), drawerGuide(d));
}
function paintDrawerAll() {
  const d = drawerDevice();
  if (!d) return;
  put($("#dr-actions"), drawerActions(d));
  put($("#dr-danger"), drawerDanger(d));
  const mv = $("#mv"), go2 = $("#mvgo");
  if (mv) mv.onchange = () => { go2.disabled = mv.value === d.profile_id; };
  paintDrawerData();
}

function openDrawer(id) {
  if (drawerState && drawerState.id === id) return;
  closeDrawer(true);
  const d = devices.find((x) => x.id === id);
  const root = $("#drawer-root");
  if (!root) return;
  const state = (drawerState = { id, detail: null, opener: document.activeElement, poll: null, allHistory: false, version: ++drawerCounter });
  if (!d) {
    put(root, h\`<div id="scrim" data-act="close-drawer"></div><aside id="drawer" role="dialog" aria-modal="true" aria-label="TV not found" tabindex="-1"><div class="dhead"><h2 style="flex:1">That TV isn't here any more</h2><button type="button" class="iconbtn" data-act="close-drawer" aria-label="Close">\${icon("close")}</button></div><p class="muted">It may have been removed. Go back to the list.</p></aside>\`);
    return;
  }
  put(root, h\`<div id="scrim" data-act="close-drawer"></div><aside id="drawer" role="dialog" aria-modal="true" aria-labelledby="dr-title" tabindex="-1"><div id="dr-head"></div><div id="dr-check"></div><div id="dr-problems"></div><div id="dr-actions"></div><div id="dr-history"></div><div id="dr-guide"></div><div id="dr-danger"></div></aside>\`);
  paintDrawerAll();
  patchTvs();
  const closeBtn = $("#drawer [data-act=close-drawer]");
  if (closeBtn) closeBtn.focus();
  loadDrawer(state);
  // The line behind the household shows in the header once the lines are known.
  if (!linesData) api("/api/admin/lines").then((l) => { linesData = l; if (drawerState === state) paintDrawerData(); }).catch(() => {});
}
let drawerCounter = 0;

async function loadDrawer(state) {
  try {
    const det = await api("/api/admin/devices/" + state.id);
    if (drawerState !== state) return;
    state.detail = det;
  } catch (e) {
    if (drawerState !== state) return;
    state.detail = { diagnostics: [], commands: [], suggestions: [] };
    toast("Couldn't load this TV's history: " + e.message, "error");
  }
  paintDrawerData();
}

function closeDrawer(silent) {
  if (!drawerState) return;
  const s = drawerState;
  drawerState = null;
  if (s.poll) clearTimeout(s.poll.timer);
  put($("#drawer-root"), "");
  if (!silent) { patchTvs(); if (s.opener && s.opener.focus && s.opener.isConnected) s.opener.focus(); }
}
// The address says which TV is open; this follows it.
function syncDrawer() {
  if (route.name !== "tvs") return;
  if (route.id) openDrawer(route.id); else { const had = drawerState; closeDrawer(false); if (had) patchTvs(); }
}

// After a command, look again every few seconds for a minute so the answer appears by itself.
function startPoll() {
  const state = drawerState;
  if (!state) return;
  if (state.poll) clearTimeout(state.poll.timer);
  const until = Date.now() + 60000;
  const tick = async () => {
    if (drawerState !== state) return;
    try {
      const [det, list] = await Promise.all([api("/api/admin/devices/" + state.id), api("/api/admin/devices")]);
      if (drawerState !== state) return;
      state.detail = det; devices = list.devices || devices;
      paintDrawerData(); patchTvs();
      const pending = (det.commands || []).some((c) => !c.acked_at && Date.now() - c.created_at < 10 * 60 * 1000);
      if (!pending || Date.now() > until) { state.poll = null; return; }
    } catch { if (drawerState !== state) return; }
    if (Date.now() > until) { state.poll = null; return; }
    state.poll = { timer: setTimeout(tick, 4000) };
  };
  state.poll = { timer: setTimeout(tick, 4000) };
}

async function sendCommand(type) {
  const d = drawerDevice();
  if (!d) return;
  let payload = null;
  if (type === "message") { const t = await promptDialog({ title: "Show a message on " + d.nickname, label: "Message to show on the TV", multiline: true, confirm: "Send message" }); if (t == null) return; payload = { text: t }; }
  if (type === "restart" && !(await confirmDialog({ title: "Restart the app?", message: h\`Restart Family TV on <strong>\${d.nickname}</strong>? Whatever is playing there stops.\`, confirm: "Restart" }))) return;
  if (type === "uninstall" && !(await confirmDialog({ title: "Uninstall the app?", message: h\`Show the uninstall prompt on <strong>\${d.nickname}</strong>. Someone at the TV has to press OK, and Family TV must be open on it.\`, confirm: "Show the prompt", danger: true }))) return;
  await api("/api/admin/devices/" + d.id + "/commands", { method: "POST", body: JSON.stringify({ type, payload }) });
  toast(cmdName(type) + " sent to " + d.nickname + ". It arrives within a minute if the TV is on.");
  const state = drawerState;
  if (state) { try { state.detail = await api("/api/admin/devices/" + d.id); paintDrawerData(); } catch {} startPoll(); }
}

async function refreshDevices() {
  const r = await api("/api/admin/devices");
  devices = r.devices || [];
  patchTvs();
  if (drawerState) paintDrawerAll();
}

Object.assign(ACTS, {
  "close-drawer": () => { if (route.name === "tvs" && route.id) go("/tvs"); else closeDrawer(false); },
  "more-history": () => { if (drawerState) { drawerState.allHistory = true; paintDrawerData(); } },
  cmd: (t) => run(() => sendCommand(t.dataset.cmd)),
  "rename-tv": () => run(async () => {
    const d = drawerDevice();
    if (!d) return;
    const name = await promptDialog({ title: "Rename this TV", label: "Name (e.g. Mom living room)", value: d.nickname, confirm: "Rename" });
    if (name == null) return;
    await api("/api/admin/devices/" + d.id, { method: "PATCH", body: JSON.stringify({ nickname: name }) });
    toast("Renamed to " + name.slice(0, 60));
    await refreshDevices();
  }),
  "move-tv": () => run(async () => {
    const d = drawerDevice(), mv = $("#mv");
    if (!d || !mv) return;
    const to = profiles.find((x) => x.id === mv.value);
    await api("/api/admin/devices/" + d.id, { method: "PATCH", body: JSON.stringify({ profileId: mv.value }) });
    toast(d.nickname + " moved to " + (to ? to.name : "that household") + ". It reloads within a minute.");
    await refreshDevices();
    startPoll();
  }),
  "lock-tv": () => run(async () => {
    const d = drawerDevice();
    if (!d) return;
    let body;
    if (d.lock_message) {
      if (!(await confirmDialog({ title: "Unlock this TV?", message: h\`<strong>\${d.nickname}</strong> can play again within a minute.\`, confirm: "Unlock" }))) return;
      body = { locked: false };
    } else {
      const msg = await promptDialog({ title: "Lock " + d.nickname, message: "It stops playing and shows this message until you unlock it.", label: "Message on the TV", value: DEFAULT_LOCK, multiline: true, confirm: "Lock this TV", required: false });
      if (msg == null) return;
      body = { locked: true, lockMessage: msg };
    }
    await api("/api/admin/devices/" + d.id, { method: "PATCH", body: JSON.stringify(body) });
    toast(body.locked ? d.nickname + " is locked." : d.nickname + " is unlocked.");
    await refreshDevices();
  }),
  "remove-tv": () => run(async () => {
    const d = drawerDevice();
    if (!d) return;
    if (!(await confirmDialog({ title: "Remove " + d.nickname + "?", message: h\`<strong>\${d.nickname}</strong> is taken off this list and shows a new pairing code. You pair it again to bring it back.\`, confirm: "Remove TV", danger: true }))) return;
    await api("/api/admin/devices/" + d.id, { method: "DELETE" });
    toast(d.nickname + " was removed.");
    devices = devices.filter((x) => x.id !== d.id);
    go("/tvs");
  }),
  "apply-fix": (t) => run(async () => {
    const d = drawerDevice(), s = drawerState && drawerState.detail && drawerState.detail.suggestions[+t.dataset.i];
    if (!d || !s || !s.action) return;
    if (!(await confirmDialog({ title: s.action.label + "?", message: h\`This changes the server order for every TV in <strong>\${d.profile_name}</strong>.\`, confirm: "Apply" }))) return;
    await api("/api/admin/profiles/" + d.profile_id + "/primary-server", { method: "POST", body: JSON.stringify({ sourceId: s.action.sourceId, url: s.action.url }) });
    toast("Done. The TVs reload within a minute.");
    startPoll();
  }),
});

// Pair a TV: its code, a name, and the household it joins.
async function openPairDialog(code, profileId) {
  if (!profiles.length) { try { profiles = (await api("/api/admin/profiles")).profiles || []; } catch (e) { return toast(e.message, "error"); } }
  const opts = profiles.map((x) => h\`<option value="\${x.id}"\${x.id === profileId ? raw(" selected") : ""}>\${x.name}</option>\`);
  const r = await dialog({
    title: "Pair a TV", confirm: "Pair this TV",
    body: h\`<p class="dlgmsg">Open Family TV on the TV and type the code it shows.</p>
      <label class="fl" for="pc">Code on the TV</label><input id="pc" maxlength="6" autocomplete="off" autocapitalize="characters" style="text-transform:uppercase" value="\${code || ""}" \${code ? "" : raw("data-autofocus")}>
      <label class="fl" for="pn">Name (e.g. Mom living room)</label><input id="pn" maxlength="60" \${code ? raw("data-autofocus") : ""}>
      <label class="fl" for="pp">Household</label><select id="pp">\${opts.length ? opts : h\`<option value="">Create a household first</option>\`}</select>\`,
    onSubmit: async (f) => {
      const body = { code: f.querySelector("#pc").value.trim(), nickname: f.querySelector("#pn").value.trim(), profileId: f.querySelector("#pp").value };
      if (!body.code) throw new Error("Type the code the TV shows.");
      if (!body.nickname) throw new Error("Give the TV a name.");
      if (!body.profileId) throw new Error("Pick a household. Create one first if there are none.");
      return api("/api/admin/pair", { method: "POST", body: JSON.stringify(body) });
    },
  });
  if (!r) return;
  toast("TV paired.");
  // Pairing from a household's page must not throw away what is typed there; elsewhere, show the new TV.
  if (route.name === "households" && route.id) return toast("Reopen the household to see the new TV.");
  if (route.name === "tvs") await refreshDevices();
  go("/tvs/" + r.value.deviceId);
}

// ---------- Home: what needs you ----------

const linesList = () => (linesData && linesData.lines) || [];
const tvsOnLine = (l) => devices.filter((d) => (l.profiles || []).some((p) => p.id === d.profile_id));
const nameList = (names, max = 3) => names.length <= max ? names.join(", ") : names.slice(0, max).join(", ") + " and " + (names.length - max) + " more";

// Everything that needs the owner, worst first. Each item has one action that goes to the fix.
function attentionItems(usageOff) {
  const items = [], renewable = !!(linesData && linesData.configured);
  for (const l of linesList()) {
    const tvs = tvsOnLine(l), who = (l.profiles || []).map((p) => p.name);
    const to = renewable ? "#/lines/" + encodeURIComponent(l.username) : "#/lines";
    if (l.daysLeft != null && l.daysLeft < 0) items.push({ rank: 1000 + Math.min(-l.daysLeft, 99), kind: "bad", chip: "Line expired", title: l.name + " expired " + plural(-l.daysLeft, "day") + " ago",
      detail: tvs.length ? plural(tvs.length, "TV") + " in " + nameList(who) + " can no longer play." : "No TV uses it right now.", action: renewable ? "Renew" : "Open line", href: to });
    else if (l.daysLeft != null && l.daysLeft <= 30) items.push({ rank: (l.daysLeft <= 7 ? 900 : 500) - l.daysLeft, kind: l.daysLeft <= 7 ? "bad" : "warn", chip: l.daysLeft === 0 ? "Expires today" : "Expires in " + l.daysLeft + " d", title: l.name + (l.daysLeft === 0 ? " expires today" : " expires in " + plural(l.daysLeft, "day")),
      detail: tvs.length ? plural(tvs.length, "TV") + " in " + nameList(who) + " will stop playing." : "No TV uses it right now.", action: renewable ? "Renew" : "Open line", href: to });
    if (l.enabled === false && !(l.daysLeft != null && l.daysLeft < 0)) items.push({ rank: 950, kind: "bad", chip: "Line disabled", title: l.name + " is disabled on the panel", detail: tvs.length ? plural(tvs.length, "TV") + " can't play on it." : "No TV uses it right now.", action: "Open line", href: "#/lines" });
  }
  const latest = latestVersions(), stale2 = [];
  for (const d of devices) {
    const i = tvInfo(d), open = "#/tvs/" + d.id;
    if (i.crashed) items.push({ rank: 800 + i.crashAt / 1e13, kind: "bad", chip: "Crashed", title: d.nickname + " crashed " + fmtWhen(i.crashAt), detail: firstLine(d.status.lastCrash.trace, 140) || "The app closed unexpectedly.", action: "See crash", href: open });
    else if (i.failing) items.push({ rank: i.check.severity >= 3 ? 750 : 450, kind: i.check.severity >= 3 ? "bad" : "warn", chip: "Check failed", title: d.nickname + ": " + i.check.label, detail: i.check.advice, action: "Open TV", href: open });
    if (!i.online && i.offlineDays >= 1) items.push({ rank: 400 + Math.min(i.offlineDays, 99), kind: "warn", chip: "Offline " + i.offlineDays + " d", title: d.nickname + " has been offline for " + plural(i.offlineDays, "day"), detail: "Last seen " + (d.last_seen ? fmtDay(d.last_seen) : "never") + (d.app_version ? " on " + d.app_version : "") + ". It may be unplugged.", action: "Open TV", href: open });
    if (i.locked) items.push({ rank: 200, kind: "info", chip: "Locked", title: d.nickname + " is locked", detail: d.lock_message, action: "Open TV", href: open });
    if (d.app_version && latest[appName(d)] && verLess(d.app_version, latest[appName(d)])) stale2.push(d);
  }
  if (stale2.length) items.push({ rank: 300, kind: "info", chip: "Out of date", title: plural(stale2.length, "TV") + (stale2.length === 1 ? " is" : " are") + " behind on the app",
    detail: nameList(stale2.map((d) => d.nickname)) + ". Newest seen: " + Object.entries(latestVersions()).map(([a, v]) => (a === "app" ? "" : a + " ") + v).join(", ") + ".", action: "Open TV", href: "#/tvs/" + stale2[0].id });
  if (usageOff && usageOff.length) items.push({ rank: 100, kind: "info", chip: "No stats", title: plural(usageOff.length, "household") + " send" + (usageOff.length === 1 ? "s" : "") + " no usage stats", detail: nameList(usageOff) + ". Turn on Usage stats to see how they use it.", action: "Review", href: "#/insights" });
  return items.sort((a, b) => b.rank - a.rank);
}

function dayRange(daily) {
  if (!daily.length) return [];
  const by = Object.fromEntries(daily.map((d) => [d.day, d])), out = [];
  const t0 = Date.parse(daily[0].day + "T00:00:00Z"), t1 = Date.parse(daily[daily.length - 1].day + "T00:00:00Z");
  for (let t = t0; t <= t1; t += DAY) { const k = new Date(t).toISOString().slice(0, 10); out.push(by[k] || { day: k, plays: 0, fails: 0, errors: 0, events: 0, devices: 0 }); }
  return out;
}
const weekday = (day) => new Date(day + "T12:00:00").toLocaleDateString([], { weekday: "short" });

function homeStats(usage) {
  const online = devices.filter(isOnline).length, offlineOver = devices.filter((d) => !isOnline(d) && tvInfo(d).offlineDays >= 1).length;
  const watching = devices.map(tvInfo).filter((i) => i.playing).length;
  const lines = linesList(), known = lines.filter((l) => l.daysLeft != null);
  const expiring = known.filter((l) => l.daysLeft >= 0 && l.daysLeft <= 30).length, expired = known.filter((l) => l.daysLeft < 0).length;
  const week = usage ? usage.daily.slice(-7) : [], fails = week.reduce((a, d) => a + d.fails, 0), plays = week.reduce((a, d) => a + d.plays, 0);
  const tile = (label, value, sub, kind) => h\`<div class="card stat"><div class="l">\${label}</div><div class="v">\${value}</div><div class="s \${kind ? "rk-" + kind : "muted"}">\${sub}</div></div>\`;
  return h\`\${tile("TVs online", online + " of " + devices.length, offlineOver ? offlineOver + " offline over a day" : "None offline for long", offlineOver ? "warn" : "ok")}
    \${tile("Watching now", watching, watching ? "of " + online + " online" : "Nothing playing", "")}
    \${linesData ? tile("Lines expiring in 30 days", expiring, expired ? expired + " already expired" : "None expired", expired ? "bad" : expiring ? "warn" : "ok") : tile("Lines expiring in 30 days", "—", "Lines not loaded", "")}
    \${usage ? tile("Failed plays this week", fails, plays + " plays started", "") : tile("Failed plays this week", "—", "No usage stats yet", "")}\`;
}

function homeAttention(items) {
  if (!items.length) return h\`<div class="empty"><strong>All good.</strong>\${devices.length ? plural(devices.length, "TV") + ", nothing needs you." : "No TVs yet. Pair one to get started."}</div>\`;
  return h\`<div class="list">\${items.map((r) => h\`<div class="attn">\${chip(r.kind, r.chip, true)}<div class="tx"><div class="t">\${r.title}</div><div class="d">\${r.detail}</div></div><a class="btn sm act" href="\${r.href}">\${r.action}</a></div>\`)}</div>\`;
}

function homeSide(usage) {
  // Every TV with a status dot: green glowing while watching, green when on, grey when off; and a dot for its line when it has expired (red) or ends within 30 days (orange).
  const order = (i) => (i.playing ? 0 : i.online ? 1 : 2);
  const tvs = devices.map(tvInfo).sort((a, b) => order(a) - order(b) || String(a.d.nickname || "").localeCompare(String(b.d.nickname || "")));
  const days = usage ? dayRange(usage.daily).slice(-7) : [], max = Math.max(1, ...days.map((d) => d.plays));
  const tvDot = (i) => i.playing ? h\`<span class="dot glow watch" role="img" aria-label="Watching"></span>\` : i.online ? h\`<span class="dot on" role="img" aria-label="On"></span>\` : h\`<span class="dot off" role="img" aria-label="Off"></span>\`;
  const lineDot = (d) => {
    const l = lineOfDevice(d);
    if (!l || l.daysLeft == null || l.daysLeft > 30) return "";
    return l.daysLeft < 0 ? h\`<span class="ln rk-bad"><span class="dot glow exp" aria-hidden="true"></span>Expired</span>\` : h\`<span class="ln" style="color:var(--warn)"><span class="dot glow soon" aria-hidden="true"></span>\${plural(l.daysLeft, "day")} left</span>\`;
  };
  return h\`<section class="card pad"><h2 style="font-size:17px;margin-bottom:8px">TVs</h2>\${tvs.length ? tvs.map((i) => h\`<div class="tvdot">\${tvDot(i)}<div style="flex:1;min-width:0"><div style="font-size:14px;font-weight:600"><a href="#/tvs/\${i.d.id}" style="color:inherit">\${i.d.nickname}</a></div><div class="small muted">\${i.playing ? (i.playing.title || "Watching") + (typeof i.playing.since === "number" && i.playing.since > 0 ? " · since " + fmtClock(i.playing.since) : "") : i.online ? "On, nothing playing" : "Off · seen " + ago(i.d.last_seen)}</div></div>\${lineDot(i.d)}</div>\`) : h\`<p class="muted small" style="margin:0">No TVs yet.</p>\`}
      <div class="legend"><span><span class="dot watch"></span>Watching</span><span><span class="dot on"></span>On</span><span><span class="dot off"></span>Off</span><span><span class="dot exp"></span>Line expired</span><span><span class="dot soon"></span>Line ends within 30 days</span></div></section>
    <section class="card pad"><div class="row" style="align-items:baseline"><h2 style="font-size:17px">Plays, last 7 days</h2><a href="#/insights" class="small" style="margin-left:auto">Insights</a></div>
    \${days.length ? h\`<div class="week" role="img" aria-label="\${days.map((d) => weekday(d.day) + ": " + d.plays + " plays, " + d.fails + " failed").join("; ")}">\${days.map((d) => h\`<div class="c"><i class="f" style="height:\${Math.min(40, d.fails * 6)}px"></i><i style="height:\${Math.max(d.plays ? 3 : 0, Math.round(d.plays / max * 64))}px"></i><span>\${weekday(d.day)}</span></div>\`)}</div>
      <p class="hint">Amber: plays. Red: failed plays.</p>\` : h\`<p class="muted small">\${usage ? "No plays recorded this week yet." : "No usage numbers yet."}</p>\`}</section>\`;
}

let homeUsage = null;
function paintHome() {
  const items = attentionItems(homeUsage ? homeUsage.statsOff : null);
  attnCount = items.filter((x) => x.kind !== "info").length;
  renderNav();
  const on = $("#hm-stats");
  if (!on) return;
  put(on, homeStats(homeUsage));
  put($("#hm-attn"), homeAttention(items));
  put($("#hm-side"), homeSide(homeUsage));
}

async function loadHome() {
  const [d, p, l, pn, u] = await Promise.all([api("/api/admin/devices"), api("/api/admin/profiles"), api("/api/admin/lines"), api("/api/admin/panel").catch(() => null), api("/api/admin/usage?days=7").catch(() => null)]);
  return { d, p, l, pn, u };
}
function takeHome(r) {
  devices = r.d.devices || []; profiles = r.p.profiles || []; linesData = r.l; homeUsage = r.u && r.u.daily ? r.u : null;
  if (r.pn) { panelInfo = r.pn; setCredits(r.pn); }
}

async function pageHome(version) {
  put($("#app"), h\`<div class="wrap">\${pageHead("Home", "", "")}\${loadingCard()}</div>\`);
  const r = await loadHome();
  if (stale(version, "home")) return;
  takeHome(r);
  const sub = new Date().toLocaleDateString([], { weekday: "long", month: "short", day: "numeric" }) + " · " + plural(devices.length, "TV") + " in " + plural(profiles.length, "household");
  put($("#app"), h\`<div class="wrap">\${pageHead("Home", sub, "")}
    <section class="stats" id="hm-stats" aria-label="At a glance"></section>
    <div class="homegrid"><section class="card" aria-label="Needs you"><div class="row" style="padding:18px 20px 10px"><h2 style="font-size:17px">Needs you</h2><span class="small muted">Worst first. Each row has one fix.</span></div><div id="hm-attn"></div></section>
    <div class="sidecol" id="hm-side"></div></div></div>\`);
  pageShown = "home";
  paintHome();
}

// ---------- Lines ----------

const leftKind = (l) => (l.daysLeft == null ? "idle" : l.daysLeft <= 7 ? "bad" : l.daysLeft <= 30 ? "warn" : "ok");
// Days left as words, coloured by how urgent: used on the Lines page and in the household editor.
function leftText(l) {
  if (l.daysLeft == null) return h\`<span class="muted">unknown</span>\`;
  if (l.daysLeft < 0) return h\`<span class="rk-bad">expired \${plural(-l.daysLeft, "day")} ago</span>\`;
  return h\`<span class="rk-\${leftKind(l)}">\${plural(l.daysLeft, "day")} left</span>\`;
}
const expireDate = (l) => { const t = l.expire ? Date.parse(String(l.expire).slice(0, 10) + "T12:00:00") : NaN; return Number.isNaN(t) ? null : t; };
// About when the line would end if renewed now: from its end date, or from today when that has passed.
function newExpiry(l, months) {
  const t = expireDate(l), base = new Date(t && t > Date.now() ? t : Date.now());
  base.setMonth(base.getMonth() + months);
  return base.getTime();
}

function screensText(l) {
  const tvs = tvsOnLine(l).length, max = l.maxConnections;
  if (!max) return h\`<span>\${plural(tvs, "TV")}</span>\`;
  if (tvs > max) return h\`<span class="over" title="Only \${plural(max, "screen")} can play at once on this line">\${plural(tvs, "TV")} on \${plural(max, "screen")}</span>\`;
  return h\`<span>\${plural(tvs, "TV")}</span><div class="small muted">\${plural(max, "screen")} allowed</div>\`;
}

function lineRow(l, i, configured) {
  const k = leftKind(l), urgent = l.daysLeft != null && l.daysLeft <= 30;
  const who = (l.profiles || []).length ? l.profiles.map((p) => h\`<a href="#/households/\${p.id}">\${p.name}</a>\`).reduce((a, b) => (a.length ? [...a, ", ", b] : [b]), []) : h\`<span class="muted">Not on a household</span>\`;
  return h\`<div class="lrow2" data-line="\${i}"><div><div class="n">\${l.name}</div><div class="u">\${l.username}\${l.note && l.note !== l.name ? " · " + l.note : ""}</div>
    \${l.error ? h\`<div class="small err">\${l.error}</div>\` : l.enabled === false ? h\`<div class="small err">Disabled on the panel</div>\` : ""}</div>
    <div><span class="lbl">Household</span><span class="small">\${who}</span></div>
    <div><span class="lbl">Time left</span><div class="left">\${leftText(l)}</div>\${l.expire ? h\`<div class="small muted">\${l.daysLeft != null && l.daysLeft < 0 ? "Expired" : "Expires"} \${fmtDay(expireDate(l) ?? Date.now())}</div>\` : ""}
      \${l.daysLeft == null ? "" : h\`<div class="bar rk-\${k}" aria-hidden="true"><i style="width:\${Math.max(3, Math.min(100, Math.round(Math.max(0, l.daysLeft) / 180 * 100)))}%"></i></div>\`}</div>
    <div class="small"><span class="lbl">Screens</span>\${screensText(l)}</div>
    <div class="lacts2">\${configured ? h\`<button type="button" class="btn sm\${urgent || (l.daysLeft != null && l.daysLeft < 0) ? " primary" : ""}" data-act="renew-line" data-i="\${i}" aria-label="Renew \${l.name}">Renew</button>\` : ""}<button type="button" class="btn sm" data-act="line-details" data-i="\${i}" aria-label="Details for \${l.name}">Details</button></div></div>\`;
}

function linesBody(panel, data) {
  const lines = data.lines || [], configured = !!(panel && panel.configured);
  let html = "";
  if (!configured) html += h\`<div class="card pad" style="margin-bottom:20px"><h2 style="font-size:17px;margin-bottom:6px">Connect the 8K panel</h2><p style="margin:0">Add your reseller API key to the portal as the secret <code>IPTV_PANEL_API_KEY</code>, then redeploy it. This page then shows how long each line has left, and lets you renew or create lines.</p></div>\`;
  else if (panel.error) html += h\`<div class="card pad errcard" style="margin-bottom:20px" role="alert"><h2>The panel says no</h2><p style="margin:6px 0 0">\${panel.error}</p></div>\`;
  if (!lines.length) return h\`\${html}<div class="card"><div class="empty"><strong>No lines yet</strong>Add the lines you already have, or create a new one.<p><button type="button" class="btn" data-act="add-existing">Add existing lines</button> <button type="button" class="btn primary" data-act="add-line">New line</button></p></div></div>\`;
  return h\`\${html}<div class="card" style="overflow:hidden"><div class="lhead"><span>Line</span><span>Household</span><span>Time left</span><span>Screens</span><span></span></div>\${lines.map((l, i) => lineRow(l, i, configured))}</div>
    <p class="hint">Don't see a line? <button type="button" class="textbtn" data-act="add-existing">Add lines you already have</button></p>\`;
}

async function pageLines(version, refresh) {
  put($("#app"), h\`<div class="wrap">\${pageHead("Lines", "", "")}\${loadingCard(refresh ? "Asking the panel about every line…" : "Loading lines…")}</div>\`);
  const [panel, data, p, d] = await Promise.all([api("/api/admin/panel"), api("/api/admin/lines" + (refresh ? "?refresh=1" : "")), api("/api/admin/profiles"), api("/api/admin/devices")]);
  if (stale(version, "lines")) return;
  panelInfo = panel; linesData = data; profiles = p.profiles || []; devices = d.devices || [];
  setCredits(panel);
  const n = (data.lines || []).length, configured = !!panel.configured;
  const sub = plural(n, "line") + (configured && panel.reseller ? " · " + panel.reseller.credits + " panel credits" : "") + (configured && panel.reseller ? " · reseller " + panel.reseller.username : "");
  put($("#app"), h\`<div class="wrap">\${pageHead("Lines", sub, configured ? h\`<button type="button" class="btn" data-act="check-lines">Check all</button><button type="button" class="btn primary" data-act="add-line">New line</button>\` : "", !configured)}<div id="lbody">\${linesBody(panel, data)}</div></div>\`);
  pageShown = "lines";
  // A link from Home or a TV: #/lines/<username> opens that line's renew dialog.
  const open = route.id && (data.lines || []).find((l) => l.username === route.id);
  if (open && configured) { history.replaceState(null, "", "#/lines"); currentHash = "#/lines"; route = { name: "lines", id: null }; openRenew(open); }
}

async function openRenew(l) {
  const months = (panelInfo && panelInfo.months) || [1, 3, 6, 12];
  const credits = panelInfo && panelInfo.reseller ? panelInfo.reseller.credits : null;
  const tvs = tvsOnLine(l).length, gone = l.daysLeft != null && l.daysLeft < 0;
  let sel = months.includes(3) ? 3 : months[0];
  const summary = (m) => fmtDay(newExpiry(l, m));
  const r = await dialog({
    title: "Renew " + l.name, confirm: "Renew for " + plural(sel, "month"),
    body: h\`<p class="dlgmsg">\${l.username} · \${gone ? "Expired " + fmtDay(expireDate(l) ?? Date.now()) + "." : l.expire ? "Expires " + fmtDay(expireDate(l) ?? Date.now()) + "." : "Expiry unknown."}\${gone && tvs ? " " + plural(tvs, "TV") + " can't play until it is renewed." : ""}</p>
      <fieldset class="lengths" role="radiogroup"><legend>Length</legend>\${months.map((m) => h\`<label class="len"><input type="radio" name="len" value="\${m}"\${m === sel ? raw(" checked") : ""}><b>\${plural(m, "month")}</b><span>to \${summary(m)}</span></label>\`)}</fieldset>
      <div class="sumbox"><div><span class="muted">New expiry (about)</span><strong id="newexp">\${summary(sel)}</strong></div>\${credits != null ? h\`<div><span class="muted">Panel credits now</span><strong>\${credits}</strong></div>\` : ""}</div>
      <p class="hint">Renewing uses panel credits. The panel decides how many.</p>\`,
    onOpen: (f) => { f.onchange = () => { const v = f.querySelector("input[name=len]:checked"); if (!v) return; sel = +v.value; f.querySelector("#newexp").textContent = summary(sel); f.querySelector("#dlg-ok").textContent = "Renew for " + plural(sel, "month"); }; },
    onSubmit: () => api("/api/admin/lines/renew", { method: "POST", body: JSON.stringify({ username: l.username, months: sel }) }),
  });
  if (!r) return;
  toast(l.name + " renewed for " + plural(sel, "month") + ".");
  refreshCredits();
  if (route.name === "lines") render(); else if (route.name === "home") render();
}

async function openLineDetails(l) {
  const used = (l.profiles || []).length;
  const r = await dialog({
    title: l.name, confirm: "Save sorter link", wide: true,
    body: h\`<p class="dlgmsg">\${l.username}\${l.note && l.note !== l.name ? " · " + l.note : ""}<br>\${l.checkedAt ? "Checked " + ago(l.checkedAt) + "." : "Not checked yet."}\${l.error ? " Panel: " + l.error : ""}\${l.enabled === false ? " Disabled on the panel." : ""}</p>
      <label class="fl" for="sorter">Package sorter link</label><input id="sorter" value="\${l.sorterUrl || ""}" placeholder="https://…" autocomplete="off">
      <p class="hint">The provider page where this subscriber picks and orders channels; the app shows it as a QR code in Settings. Leave empty to clear it.</p>
      <div class="dz" style="margin-top:16px">\${used ? h\`<span class="small muted">In use by \${l.profiles.map((p) => p.name).join(", ")}. Take it off the household before removing it from this list.</span>\` : h\`<button type="button" class="btn sm danger" data-act="forget-line" data-u="\${l.username}">Remove from list</button>\`}</div>\`,
    onSubmit: async (f) => {
      const sorterUrl = f.querySelector("#sorter").value.trim();
      await api("/api/admin/lines/sorter", { method: "POST", body: JSON.stringify({ username: l.username, sorterUrl }) });
      return sorterUrl;
    },
  });
  if (!r) return;
  toast(r.value ? "Sorter link saved for " + l.name + ". Its TVs and phones show it within a minute." : "Sorter link cleared for " + l.name + ".");
  if (route.name === "lines") render();
}

async function openNewLine(profileId) {
  let panel = panelInfo;
  if (!panel || !panel.packages) { try { panel = panelInfo = await api("/api/admin/panel"); } catch (e) { return toast(e.message, "error"); } }
  if (!panel.configured || panel.error) return toast(panel.error || "Connect the 8K panel first (IPTV_PANEL_API_KEY).", "error");
  if (!profiles.length) { try { profiles = (await api("/api/admin/profiles")).profiles || []; } catch (e) { return toast(e.message, "error"); } }
  const monthOpts = (panel.months || [1, 3, 6, 12]).map((m) => h\`<option value="\${m}">\${plural(m, "month")}</option>\`);
  const pkgs = (panel.packages || []).map((x) => h\`<option value="\${x.id}">\${x.name}</option>\`);
  const popts = profiles.map((x) => h\`<option value="\${x.id}"\${x.id === profileId ? raw(" selected") : ""}>\${x.name}</option>\`);
  const r = await dialog({
    title: "New line", confirm: "Create line", wide: true,
    body: h\`<p class="dlgmsg">Creates a line on the panel and uses credits\${panel.reseller ? " (you have " + panel.reseller.credits + ")" : ""}. With a household, it is added there and its TVs pick it up within a minute.</p>
      <div class="grid2"><div><label class="fl" for="nprof">Household</label><select id="nprof"><option value="">No household yet</option>\${popts}</select></div>
      <div><label class="fl" for="npkg">Package</label><select id="npkg">\${pkgs.length ? pkgs : h\`<option value="">No packages from the panel</option>\`}</select></div>
      <div><label class="fl" for="nmon">Length</label><select id="nmon">\${monthOpts}</select></div>
      <div><label class="fl" for="nname">Name</label><input id="nname" value="8K line"></div></div>\`,
    onSubmit: async (f) => {
      const body = { profileId: f.querySelector("#nprof").value, packageId: f.querySelector("#npkg").value, months: +f.querySelector("#nmon").value, name: f.querySelector("#nname").value };
      if (!body.packageId) throw new Error("The panel gave no packages to choose from.");
      const res = await api("/api/admin/lines/new", { method: "POST", body: JSON.stringify(body) });
      if (!res.ok) throw new Error(res.error + (res.url ? " Link: " + res.url : ""));
      return res;
    },
  });
  if (!r) return;
  toast("Line " + (r.value.username || "") + " created" + (r.value.sourceId ? " and added to the household." : "."));
  refreshCredits();
  if (route.name === "lines" || route.name === "home") render(); else if (route.name === "households" && route.id) toast("Reopen the household to see the new line.");
}

async function openAddExisting() {
  const r = await dialog({
    title: "Add lines you already have", confirm: "Add lines", wide: true,
    body: h\`<p class="dlgmsg">The panel has no way to list your lines, so add each one here once. Paste its playlist (M3U) link from the panel, one per line; you can put a name before it, like <code>Grandma http://…</code>. Each is looked up on the panel before it is added. Nothing is renewed or charged.</p>
      <label class="fl" for="addlinks">Playlist links</label><textarea id="addlinks" rows="5" placeholder="Living room http://server:port/get.php?username=…&amp;password=…&amp;type=m3u_plus"></textarea>\`,
    onSubmit: async (f) => {
      const box = f.querySelector("#addlinks");
      const inputs = box.value.split("\\n").map((x) => x.trim()).filter(Boolean);
      const rows = inputs.map((x) => { const at = x.search(/https?:\\/\\//); return at < 0 ? { link: x } : { name: x.slice(0, at).trim(), link: x.slice(at).trim() }; });
      if (!rows.length) throw new Error("Paste at least one link.");
      const res = await api("/api/admin/lines/add", { method: "POST", body: JSON.stringify({ lines: rows }) });
      const bad = res.results.filter((x) => !x.ok), good = res.results.length - bad.length;
      if (!bad.length) return good;
      // Keep only the ones that failed in the box, to fix and try again.
      box.value = inputs.filter((_, i) => !res.results[i].ok).join("\\n");
      if (good) { toast(plural(good, "line") + " added."); render(); }
      throw new Error(bad.map((x) => (x.username || "A link") + ": " + x.error).join(" · "));
    },
  });
  if (!r) return;
  toast(plural(r.value, "line") + " added.");
  if (route.name === "lines") render();
}

Object.assign(ACTS, {
  "check-lines": () => run(async () => { const v = renderVersion; await pageLines(v, true); toast("Every line was checked on the panel."); }),
  "renew-line": (t) => run(() => openRenew(linesList()[+t.dataset.i])),
  "line-details": (t) => run(() => openLineDetails(linesList()[+t.dataset.i])),
  "add-existing": () => run(openAddExisting),
  "forget-line": (t) => run(async () => {
    const l = linesList().find((x) => x.username === t.dataset.u);
    if (!l) return;
    cancelDialog();
    if (!(await confirmDialog({ title: "Remove " + l.name + " from the list?", message: h\`<strong>\${l.name}</strong> (\${l.username}) leaves this list. The line stays on the panel; you can add it again later.\`, confirm: "Remove from list", danger: true }))) return;
    await api("/api/admin/lines/forget", { method: "POST", body: JSON.stringify({ username: l.username }) });
    toast(l.name + " was removed from the list.");
    render();
  }),
});

// ---------- Insights: usage, errors and the add-on catalogue ----------

let usageDays = 30;
const SCREEN_NAMES = { home: "Home", live: "Live TV", guide: "Guide", movies: "Movies", series: "TV shows", series_page: "a show's page", movie_page: "a movie's page", categories: "Categories", sports: "Sports", search: "Search", settings: "Settings", player: "the player", player_menu: "the player menu", pairing: "Pairing", update: "Update", player_docked: "the docked player", player_fullscreen: "the full-screen player", addons: "Add-ons" };
const ACTION_WORDS = { open: "Opened", leave: "Left", back: "Went back from", select: "Picked something in", hold_ok: "Held OK in", favourite_add: "Added a favourite in", favourite_remove: "Removed a favourite in", mark_watched: "Marked watched in", zap_up: "Changed channel up in", zap_down: "Changed channel down in", play_switch_copy: "Switched to another copy in", search_submit: "Searched in", search_pick: "Picked a search result in", search_empty: "Searched with no result in", update_install: "Pressed install in", exit_prompt: "Saw the exit prompt in", exit: "Left the app from" };
const VALUE_WORDS = { live: "live TV", movie: "a movie", episode: "an episode", network: "network", decoder: "decoder", timeout: "timeout", source: "source", other: "other", server_switch: "switched to a backup server" };
const words = (s) => String(s ?? "").replace(/_/g, " ");
const screenName = (s) => SCREEN_NAMES[s] || words(s);
// A usage row in plain words, e.g. "Opened Live TV" or "Started playing a movie".
function usagePhrase(r) {
  const v = r.value ? VALUE_WORDS[r.value] || words(r.value) : "";
  if (r.action === "play_start") return "Started playing" + (v ? " " + v : "") + (r.screen ? " (from " + screenName(r.screen) + ")" : "");
  if (r.action === "play_fail") return "Playback failed" + (v ? ": " + v : "");
  if (r.action === "error") return "Error" + (v ? ": " + v : "") + (r.screen ? " in " + screenName(r.screen) : "");
  if (r.action === "setting_change") return "Changed a setting" + (v ? ": " + v : "");
  return (ACTION_WORDS[r.action] || words(r.action)) + " " + screenName(r.screen) + (v ? " (" + v + ")" : "");
}
const failPhrase = (r) => (r.action === "play_fail" ? "Playback failed" : "Error") + (r.value ? ": " + (VALUE_WORDS[r.value] || words(r.value)) : "");

function insightsTabs(sub) {
  return h\`<div class="tabs" role="tablist" aria-label="Insights">\${[["usage", "Usage & errors"], ["addons", "Add-on catalogue"]].map(([k, label]) => h\`<button type="button" class="tab" role="tab" id="itab-\${k}" aria-selected="\${String(sub === k)}" data-act="insights-tab" data-k="\${k}">\${label}</button>\`)}</div>\`;
}

async function pageInsights(version) {
  const sub = route.id === "addons" ? "addons" : "usage";
  put($("#app"), h\`<div class="wrap">\${pageHead("Insights", sub === "usage" ? "Anonymous counts of screens, buttons and playback results, kept per day for a year. Never what was watched or searched." : "Extra features built into the TV apps, switched on per household.", "")}\${insightsTabs(sub)}\${loadingCard()}</div>\`);
  if (sub === "addons") return pageAddons(version);
  const u = await api("/api/admin/usage?days=" + usageDays);
  if (stale(version, "insights")) return;
  const days = dayRange(u.daily), max = Math.max(1, ...days.map((d) => d.plays + d.fails));
  const plays = u.daily.reduce((a, d) => a + d.plays, 0), fails = u.daily.reduce((a, d) => a + d.fails, 0);
  const card = (title, body, extra) => h\`<section class="card pad"><div class="cardh"><h2>\${title}</h2>\${extra || ""}</div>\${body}</section>\`;
  put($("#app"), h\`<div class="wrap">\${pageHead("Insights", "Anonymous counts of screens, buttons and playback results, kept per day for a year. Never what was watched or searched.", "")}\${insightsTabs("usage")}
    <div class="stack">
    <div class="row"><div class="seg" role="group" aria-label="Range">\${[7, 30, 90, 365].map((n) => h\`<button type="button" class="fchip" data-act="usage-days" data-n="\${n}" aria-pressed="\${String(n === u.days)}">\${n} days</button>\`)}</div></div>
    \${u.statsOff.length ? h\`<div class="callout" role="status"><div class="lh">No usage stats from \${nameList(u.statsOff, 6)}</div><p style="margin:6px 0 0">Open that household, then Settings, and tick "Usage stats (anonymous)" to start collecting.</p></div>\` : ""}
    \${card("Plays per day", days.some((d) => d.plays || d.fails) ? h\`<div class="chart" role="img" aria-label="Plays per day: \${plays} started, \${fails} failed over \${days.length} days">\${days.map((d) => h\`<div class="b" title="\${d.day}: \${d.plays} plays, \${d.fails} failed, \${d.errors} errors, \${d.devices} TVs"><i class="f" style="height:\${d.fails / max * 100}%"></i><i style="height:\${d.plays / max * 100}%"></i></div>\`)}</div>
      <div class="legend"><span><b style="background:var(--amber)"></b>Plays started (\${plays})</span><span><b style="background:#DC2626"></b>Failed (\${fails})</span><span>Hover a bar for the day.</span></div>\` : h\`<p class="muted" style="margin:0">No plays recorded in this range yet.</p>\`)}
    \${card("By TV", u.perDevice.length ? h\`<div class="scroll"><table class="tbl rt"><thead><tr><th>TV</th><th>Household</th><th>App</th><th class="num">Events</th><th class="num">Plays</th><th class="num">Failed</th><th>Last used</th></tr></thead><tbody>\${u.perDevice.map((r) => h\`<tr><td class="first" data-l="TV">\${r.deviceId ? h\`<a href="#/tvs/\${r.deviceId}">\${r.nickname}</a>\` : r.nickname}</td><td data-l="Household">\${r.profileName}</td><td data-l="App">\${r.app}</td><td class="num" data-l="Events">\${r.events}</td><td class="num" data-l="Plays">\${r.plays}</td><td class="num" data-l="Failed">\${r.fails}</td><td data-l="Last used">\${r.lastDay}</td></tr>\`)}</tbody></table></div>\` : h\`<p class="muted" style="margin:0">Nothing yet.</p>\`)}
    \${card("Most used", u.top.length ? h\`<div class="scroll"><table class="tbl rt"><thead><tr><th>What happened</th><th class="num">Times</th><th class="num">TVs</th></tr></thead><tbody>\${u.top.map((r) => h\`<tr><td class="first" data-l="What">\${usagePhrase(r)}</td><td class="num" data-l="Times">\${r.n}</td><td class="num" data-l="TVs">\${r.devices}</td></tr>\`)}</tbody></table></div>\` : h\`<p class="muted" style="margin:0">Nothing yet.</p>\`)}
    \${card("Playback failures and errors", u.failures.length ? h\`<div class="scroll"><table class="tbl rt"><thead><tr><th>What</th><th class="num">Times</th><th class="num">TVs</th></tr></thead><tbody>\${u.failures.map((r) => h\`<tr><td class="first" data-l="What">\${failPhrase(r)}</td><td class="num" data-l="Times">\${r.n}</td><td class="num" data-l="TVs">\${r.devices}</td></tr>\`)}</tbody></table></div>\` : h\`<p class="muted" style="margin:0">None in this range.</p>\`)}
    \${card("Crashes", u.crashes.length ? h\`<div class="list">\${u.crashes.map((c) => h\`<div style="padding:12px 0"><div class="row"><strong>\${c.deviceId ? h\`<a href="#/tvs/\${c.deviceId}">\${c.nickname}</a>\` : c.nickname}</strong><span class="small muted">\${fmtWhen(c.at)} · \${c.appVersion || "unknown version"}</span></div>
      <details><summary class="small">\${firstLine(c.trace)}</summary><pre>\${c.trace}</pre></details></div>\`)}</div>\` : h\`<p class="muted" style="margin:0">No crashes in this range.</p>\`)}
    </div></div>\`);
  pageShown = "insights";
}

// ---------- add-on catalogue ----------

// Paid add-ons: features already in the TV apps, switched on per household. No checkout yet, so a
// purchase is granted here by hand.
const ADDON_STATUS = [["draft", "Draft (hidden from TVs)"], ["available", "Available"], ["retired", "Retired (no longer sold; owners keep it)"]];
const addonStatusSelect = (attrs, value, id) => h\`<select \${raw(attrs)}\${id ? raw(' id="' + id + '"') : ""}>\${ADDON_STATUS.map(([v, l]) => h\`<option value="\${v}"\${v === value ? raw(" selected") : ""}>\${l}</option>\`)}</select>\`;
const dateInput = (t) => { if (!t) return ""; return dayKey(t); };

async function pageAddons(version) {
  const [data, p] = await Promise.all([api("/api/admin/addons"), api("/api/admin/profiles")]);
  if (stale(version, "insights")) return;
  profiles = p.profiles || []; addonsData = data;
  paintAddons();
  pageShown = "insights";
}

function paintAddons() {
  const data = addonsData, owned = (pid, aid) => data.purchases.find((x) => x.profile_id === pid && x.addon_id === aid);
  const statusChip = (a) => chip(a.status === "available" ? "ok" : a.status === "retired" ? "idle" : "info", a.status);
  const grid = profiles.length && data.addons.length ? h\`<div class="scroll"><table class="tbl rt"><thead><tr><th>Household</th>\${data.addons.map((a) => h\`<th>\${a.name} \${statusChip(a)}</th>\`)}<th>Member until</th></tr></thead><tbody>
    \${profiles.map((pr) => { const until = data.memberships[pr.id]; return h\`<tr><td class="first" data-l="Household"><a href="#/households/\${pr.id}">\${pr.name}</a>\${until && until <= Date.now() ? h\` \${chip("bad", "lapsed")}\` : ""}</td>
      \${data.addons.map((a) => { const o = owned(pr.id, a.id), has = !!o && o.status === "owned"; return h\`<td data-l="\${a.name}"><button type="button" class="grant" data-act="grant" data-a="\${a.id}" data-p="\${pr.id}" data-give="\${has ? "0" : "1"}" aria-pressed="\${String(has)}" aria-label="\${has ? "Take " + a.name + " away from " + pr.name : "Give " + a.name + " to " + pr.name}">\${has ? "Owned" : o ? o.status : "Grant"}</button></td>\`; })}
      <td data-l="Member until"><span class="row" style="justify-content:flex-end"><label class="sr" for="mu-\${pr.id}">Member until for \${pr.name}</label><input type="date" id="mu-\${pr.id}" data-mu="\${pr.id}" value="\${dateInput(until)}" style="width:auto;min-height:40px"><button type="button" class="btn sm" data-act="member-save" data-p="\${pr.id}" aria-label="Save membership date for \${pr.name}">Save</button></span></td></tr>\`; })}</tbody></table></div>
    <p class="hint">After the end date, a household's add-ons pause; they work again, with no new charge, once the date is moved forward. Leave it empty for no end.</p>\`
    : h\`<p class="muted" style="margin:0">\${profiles.length ? "No add-ons yet. Add the first one below." : "Create a household first."}</p>\`;
  put($("#app"), h\`<div class="wrap">\${pageHead("Insights", "Extra features built into the TV apps, switched on per household.", "")}\${insightsTabs("addons")}
    <div class="stack">
    <section class="card pad"><div class="cardh"><h2>Who has what</h2></div><p class="hint" style="margin:0 0 12px">One purchase covers every TV in that household. Drafts stay hidden from TVs. Buying isn't set up yet, so Grant gives a household an add-on by hand.</p>\${grid}</section>
    <section class="card pad"><div class="cardh"><h2>Catalogue</h2></div>\${data.addons.length ? data.addons.map((a, i) => h\`<details class="lrow" style="border-top:1px solid var(--rowline)"><summary><strong>\${a.name}</strong>&nbsp;\${statusChip(a)}&nbsp;<span class="small muted">\${a.id} · updated \${ago(a.updated_at)}</span></summary>
      <div class="grid2" style="margin-top:8px"><div><label class="fl" for="an-\${i}">Name</label><input id="an-\${i}" data-an="\${i}" value="\${a.name}"></div><div><label class="fl" for="as-\${i}">Status</label>\${addonStatusSelect('data-as="' + i + '"', a.status, "as-" + i)}</div></div>
      <label class="fl" for="ad-\${i}">Description</label><input id="ad-\${i}" data-ad="\${i}" value="\${a.description}"><p><button type="button" class="btn sm" data-act="addon-save" data-i="\${i}">Save \${a.name}</button></p></details>\`) : h\`<p class="muted" style="margin:0">No add-ons yet.</p>\`}</section>
    <section class="card pad"><div class="cardh"><h2>New add-on</h2></div><p class="hint" style="margin:0 0 8px">The id must match the one the TV apps know the feature by; it cannot be changed later.</p>
      <div class="grid2"><div><label class="fl" for="naid">Id</label><input id="naid" placeholder="multiview"></div><div><label class="fl" for="naname">Name</label><input id="naname"></div><div><label class="fl" for="nastatus">Status</label>\${addonStatusSelect("", "draft", "nastatus")}</div></div>
      <label class="fl" for="nadesc">Description</label><input id="nadesc"><p><button type="button" class="btn primary" data-act="addon-new">Add add-on</button></p></section></div></div>\`);
}

async function reloadAddons() {
  const v = renderVersion;
  const [data, p] = await Promise.all([api("/api/admin/addons"), api("/api/admin/profiles")]);
  if (v !== renderVersion || route.name !== "insights" || route.id !== "addons") return;
  addonsData = data; profiles = p.profiles || [];
  paintAddons();
}

Object.assign(ACTS, {
  "usage-days": (t) => { usageDays = Number(t.dataset.n); render(); },
  "insights-tab": (t) => go(t.dataset.k === "addons" ? "/insights/addons" : "/insights"),
  "addon-save": (t) => run(async () => {
    const i = t.dataset.i, a = addonsData.addons[+i];
    const body = { name: $('[data-an="' + i + '"]').value, description: $('[data-ad="' + i + '"]').value, status: $('[data-as="' + i + '"]').value };
    await api("/api/admin/addons/" + encodeURIComponent(a.id), { method: "PUT", body: JSON.stringify(body) });
    toast("Saved " + body.name + ".");
    await reloadAddons();
  }),
  "member-save": (t) => run(async () => {
    const pr = profiles.find((x) => x.id === t.dataset.p), v = $('[data-mu="' + t.dataset.p + '"]').value;
    // The end of that day on this computer's clock.
    const until = v ? new Date(v + "T23:59:59").getTime() : null;
    await api("/api/admin/profiles/" + t.dataset.p + "/membership", { method: "PUT", body: JSON.stringify({ until }) });
    toast(until ? pr.name + " is a member until " + fmtDay(until) + "." : pr.name + " has no membership end date.");
    await reloadAddons();
  }),
  grant: (t) => run(async () => {
    const a = addonsData.addons.find((x) => x.id === t.dataset.a), pr = profiles.find((x) => x.id === t.dataset.p), give = t.dataset.give === "1";
    if (!(await confirmDialog({ title: (give ? "Give " : "Take ") + a.name + (give ? " to " : " away from ") + pr.name + "?", message: h\`Its TVs update within a minute. This changes what <strong>\${pr.name}</strong> can use.\`, confirm: give ? "Give it" : "Take it away", danger: !give }))) return;
    await api("/api/admin/profiles/" + pr.id + "/addons/" + encodeURIComponent(a.id), { method: "POST", body: JSON.stringify({ owned: give }) });
    toast(a.name + (give ? " given to " : " taken away from ") + pr.name + ".");
    await reloadAddons();
  }),
  "addon-new": () => run(async () => {
    const body = { id: $("#naid").value.trim(), name: $("#naname").value, description: $("#nadesc").value, status: $("#nastatus").value };
    await api("/api/admin/addons", { method: "POST", body: JSON.stringify(body) });
    toast("Added " + (body.name || body.id) + ".");
    await reloadAddons();
  }),
});

// ---------- Households ----------

// A household's lines, as the lines page knows them: soonest to end first.
const profileLines = (pid) => linesList().filter((l) => (l.profiles || []).some((p) => p.id === pid)).sort((a, b) => (a.daysLeft ?? 1e9) - (b.daysLeft ?? 1e9));

function householdRows() {
  return profiles.map((pr) => {
    const tvs = devices.filter((x) => x.profile_id === pr.id), online = tvs.filter(isOnline).length, ls = profileLines(pr.id), worst = ls[0];
    const problems = tvs.map(tvInfo).filter((i) => i.problem).length;
    return h\`<a class="hh" href="#/households/\${pr.id}"><div class="tx"><div class="n">\${pr.name}</div><div class="m">\${plural(tvs.length, "TV")}\${tvs.length ? " (" + online + " online)" : ""} \\u00b7 \${ls.length ? plural(ls.length, "line") : plural(((pr.data && pr.data.sources) || []).length, "source")}</div></div>
      \${problems ? chip("warn", plural(problems, "TV") + " with problems") : ""}\${worst && worst.daysLeft != null ? chip(leftKind(worst), worst.daysLeft < 0 ? "Line expired" : worst.daysLeft + " d left") : ""}\${icon("chevron", 16)}</a>\`;
  });
}
function paintHouseholds() {
  const rows = householdRows();
  put($("#app"), h\`<div class="wrap">\${pageHead("Households", "A household is a set of IPTV lines and TVs one family uses.", h\`<button type="button" class="btn primary" data-act="add-household">New household</button>\`, false)}
    <div class="card" style="overflow:hidden">\${rows.length ? h\`<div class="list">\${rows}</div>\` : h\`<div class="empty"><strong>No households yet</strong>Create one, add its lines, then pair its TVs.<p><button type="button" class="btn primary" data-act="add-household">New household</button></p></div>\`}</div></div>\`);
}

async function pageHouseholds(version) {
  if (route.id) return openHousehold(version);
  put($("#app"), h\`<div class="wrap">\${pageHead("Households", "", "")}\${loadingCard()}</div>\`);
  const [p, d] = await Promise.all([api("/api/admin/profiles"), api("/api/admin/devices")]);
  if (stale(version, "households")) return;
  profiles = p.profiles || []; devices = d.devices || [];
  paintHouseholds();
  pageShown = "households";
  // Each household's line health arrives a moment later; the list is usable without it.
  api("/api/admin/lines").then((l) => { linesData = l; if (!stale(version, "households") && !route.id) paintHouseholds(); }).catch(() => {});
}

async function openHousehold(version) {
  const id = route.id;
  setTitle(id === "new" ? "New household" : "Household");
  if (id === "new") { pageShown = "households"; return editProfile({ name: "", data: { sources: [] } }); }
  put($("#app"), h\`<div class="wrap">\${loadingCard()}</div>\`);
  const r = await api("/api/admin/profiles");
  if (stale(version, "households")) return;
  profiles = r.profiles || [];
  const p = profiles.find((x) => x.id === id);
  if (!p) {
    put($("#app"), h\`<div class="wrap"><div class="card pad"><h2 style="font-size:17px">That household isn't here</h2><p class="muted">It may have been deleted.</p><a class="btn" href="#/households">Back to households</a></div></div>\`);
    return;
  }
  pageShown = "households";
  editProfile(p);
}

// ---------- the editor ----------

// What the panel last said about a line, for its row in the household's Lines section.
function lineFacts(l) {
  if (!l) return [];
  const bits = [h\`\${l.expire ? "expires " + l.expire + " (" : ""}\${leftText(l)}\${l.expire ? ")" : ""}\`];
  if (l.enabled === false) bits.push(h\`<span class="err">disabled on the panel</span>\`);
  if (l.maxConnections) bits.push(plural(l.maxConnections, "screen"));
  if (l.note) bits.push(l.note);
  return bits;
}

// One of the household's lines: a compact row, with its login and addresses only once Edit opens it.
function sourceRow(s, i, line, open) {
  const urls = (s.serverUrls || []).join("\\n");
  const facts = [...lineFacts(line), s.type === "m3u" ? "M3U link" : "Xtream login"];
  if (s.copyOf) facts.push(h\`<span class="muted">added from your lines; saved when you click Save</span>\`);
  return h\`<div class="lrow" data-src="\${i}"><div class="row"><strong>\${s.name || "Unnamed line"}</strong><span class="muted small">\${facts.map((f, k) => h\`\${k ? " · " : ""}\${f}\`)}</span>
    <span class="lacts"><button type="button" class="btn sm" data-editsrc aria-expanded="\${String(open)}">\${open ? "Close" : "Edit"}</button><button type="button" class="btn sm" data-rm aria-label="Remove \${s.name || "this line"} from the household">Remove</button></span></div>
    <div class="lfields"\${open ? "" : raw(" hidden")}><div class="grid2">
    <div><label class="fl" for="src-name-\${i}">Name</label><input id="src-name-\${i}" name="name" value="\${s.name}"></div>
    <div><label class="fl" for="src-type-\${i}">Type</label><select id="src-type-\${i}" name="type"><option value="xtream"\${s.type === "xtream" ? raw(" selected") : ""}>Xtream login</option><option value="m3u"\${s.type === "m3u" ? raw(" selected") : ""}>M3U link</option></select></div>
    <div><label class="fl" for="src-user-\${i}">Username</label><input id="src-user-\${i}" name="username" value="\${s.username}" autocomplete="off"></div>
    <div><label class="fl" for="src-pass-\${i}">Password</label><input id="src-pass-\${i}" name="password" type="password" value="\${s.password}" autocomplete="new-password"></div></div>
    <label class="fl" for="src-urls-\${i}">Server URLs (Xtream, one per line, backups after the main one)</label><textarea id="src-urls-\${i}" name="serverUrls" rows="2">\${urls}</textarea>
    <label class="fl" for="src-m3u-\${i}">M3U playlist URL</label><input id="src-m3u-\${i}" name="m3uUrl" value="\${s.m3uUrl}">
    <label class="fl" for="src-epg-\${i}">Guide (XMLTV) URL, optional</label><input id="src-epg-\${i}" name="epgUrl" value="\${s.epgUrl}">
    <p class="hint">Package sorter link: set it for this line on the Lines page.</p><input type="hidden" name="sorterUrl" value="\${s.sorterUrl}">
    <input type="hidden" name="id" value="\${s.id}"><input type="hidden" name="copyOf" value="\${s.copyOf}"></div></div>\`;
}

// Who uses a line, for pickers and the Lines page.
const usedByText = (l) => l.profiles.length ? "in " + l.profiles.map((x) => x.name).join(", ") : "not on a household";

// The household's lines, then a footer to add one: a line from the Lines page, or a new one from the panel.
function linesCard(draft, lines, panel, lineOf, open, addTab) {
  const head = h\`<div class="cardh"><h2>Lines</h2><button type="button" class="btn sm grow" id="adds">Enter a line by hand</button></div>
    \${draft.data.sources.length ? draft.data.sources.map((s, i) => sourceRow(s, i, lineOf(s), open.has(s.id))) : h\`<p class="muted small">No lines on this household yet. Add one below.</p>\`}\`;
  if (!lines) return h\`<div class="card pad">\${head}<div class="addline"><h3 style="font-size:15px;margin-bottom:8px">Add a line</h3><p class="muted small">Loading your lines…</p></div></div>\`;
  const canCreate = lines.configured && panel && !panel.error;
  let body;
  if (!canCreate || addTab === "existing") {
    const mine = new Set(draft.data.sources.map((s) => (s.username || "").toLowerCase()));
    const active = [], other = [];
    for (const l of lines.lines || []) {
      if (mine.has(l.username.toLowerCase())) continue;
      const opt = h\`<option value="\${l.username}">\${l.name + " · " + l.username + " · " + (l.daysLeft == null ? "status unknown" : l.daysLeft < 0 ? "expired" : plural(l.daysLeft, "day") + " left") + " · " + usedByText(l)}</option>\`;
      (l.enabled === false || (l.daysLeft != null && l.daysLeft < 0) ? other : active).push(opt);
    }
    body = active.length || other.length ? h\`<div class="row"><label class="sr" for="pickline">Line</label><select id="pickline" style="flex:1 1 220px;width:auto;min-width:0">\${active}\${other.length ? h\`<optgroup label="Expired or disabled">\${other}</optgroup>\` : ""}</select>
        <button type="button" class="btn" id="useline">Add to this household</button></div>
        <p class="hint">Copies that line here with its login and details; nothing changes until you click Save. A line used by two households shares its screens.</p>\`
      : h\`<p class="muted small">No other lines yet. Add the lines you have on the Lines page.</p>\`;
  } else {
    const months = (panel.months || [1, 3, 6, 12]).map((m) => h\`<option value="\${m}">\${plural(m, "month")}</option>\`);
    const pkgs = (panel.packages || []).map((x) => h\`<option value="\${x.id}">\${x.name}</option>\`);
    body = draft.id ? h\`<div class="grid2"><div><label class="fl" for="pnpkg">Package</label><select id="pnpkg">\${pkgs.length ? pkgs : h\`<option value="">No packages from the panel</option>\`}</select></div>
        <div><label class="fl" for="pnmon">Length</label><select id="pnmon">\${months}</select></div>
        <div><label class="fl" for="pnname">Name in the household</label><input id="pnname" value="8K line"></div></div>
        <p><button type="button" class="btn" id="pncreate">Create line</button> <span class="muted small">\${panel.reseller.credits} credits left. Uses credits; the line is added to this household right away.</span></p>\`
      : h\`<p class="muted small">Save the household first, then you can create a new line for it here.</p>\`;
  }
  const tabs = canCreate ? h\`<div class="row" role="tablist" aria-label="Add a line" style="margin-bottom:10px">\${[["existing", "Use an existing line"], ["new", "Create a new line"]].map(([k, label]) => h\`<button type="button" class="btn sm\${k === addTab ? " primary" : ""}" role="tab" aria-selected="\${String(k === addTab)}" data-addtab="\${k}">\${label}</button>\`)}</div>\` : "";
  return h\`<div class="card pad">\${head}<div class="addline"><h3 style="font-size:15px;margin-bottom:8px">Add a line</h3>\${tabs}\${body}\${panel && panel.error ? h\`<p class="small err">Panel: \${panel.error}</p>\` : ""}<div id="plmsg" class="small" role="status"></div></div></div>\`;
}

// Extra guides fill channels the provider's guide leaves thin; pins link channels the TV can't match by name.
function guidesCard(d, tvs) {
  const urls = (d.extraGuides || DEFAULT_GUIDES).join("\\n");
  const pins = Object.entries(d.guidePins || {}).map(([n, g]) => n + " = " + g).join("\\n");
  return h\`<div class="card pad"><h2 style="font-size:17px">Extra guides</h2>
    <p class="muted small">Used only for channels the provider guide leaves thin, first one first. One URL per line; empty turns them off.</p>
    <label class="fl" for="xg">Guide URLs</label><textarea id="xg" rows="4">\${urls}</textarea>
    <label class="fl" for="gp">Channel pins, one per line: channel name = guide channel id (for example CA| CTV HD = CTV.Toronto.HD.ca2)</label>
    <textarea id="gp" rows="3">\${pins}</textarea>
    <p class="hint">Each epgshare01 guide lists its channel ids in a .txt file next to it, such as epg_ripper_CA2.txt.</p></div>
    <div class="card pad"><h2 style="font-size:17px;margin-bottom:8px">How the TVs matched the guides</h2>\${tvs.length ? tvs.map((t) => h\`<div style="padding:8px 0;border-top:1px solid var(--rowline)"><strong>\${t.nickname}</strong>\${guideLine(t.status && t.status.guide) ? raw(guideLine(t.status.guide)) : h\`<div class="small muted">Hasn't reported yet.</div>\`}</div>\`) : h\`<p class="muted small" style="margin:0">No TVs in this household yet.</p>\`}</div>\`;
}

// The household's Real-Debrid account: linked from Settings on any of its TVs, shared by all of them.
function debridCard(draft) {
  if (!draft.id) return "";
  const rd = draft.realDebrid;
  return h\`<div class="card pad row"><span><strong>Real-Debrid:</strong> \${rd ? h\`connected as \${rd.username || "an account"}</span><button type="button" class="btn sm" id="rdoff" style="margin-left:auto">Disconnect</button>\`
    : h\`<span class="muted">not connected. Connect it in Settings on any TV in this household; every TV here then uses it.</span></span>\`}</div>\`;
}

// Family TV+ (RD+) is a per-profile switch; TVs pick it up with their next heartbeat. The card saves on its own.
function mountPlus(draft, card) {
  card.innerHTML = '<h2 style="font-size:17px">Family TV+</h2><p class="muted small">Turns Real-Debrid playback (RD+) on for every TV in this household, within a few minutes. It also needs the Real-Debrid API key below.</p>' +
    '<label class="chk" for="plus"><input type="checkbox" id="plus" disabled><span>Family TV+ is on for this profile</span></label><p class="small" data-status role="status" aria-live="polite">Loading…</p>';
  const box = card.querySelector("input"), status = card.querySelector("[data-status]");
  const path = "/api/admin/profiles/" + draft.id + "/plus";
  const show = (r) => { if (!r || typeof r.plus !== "boolean") throw new Error("Invalid Plus status"); box.checked = r.plus; box.disabled = false; status.textContent = r.plus ? "On." : "Off."; };
  api(path).then((r) => { if (card.isConnected) show(r); }).catch(() => { if (card.isConnected) status.textContent = "Could not load. Reopen the household to try again."; });
  box.onchange = async () => {
    const want = box.checked;
    box.disabled = true; status.textContent = "Saving…";
    try { show(await api(path, { method: "PUT", body: JSON.stringify({ plus: want }) })); toast("Family TV+ is " + (want ? "on" : "off") + "."); }
    catch { box.checked = !want; box.disabled = false; status.textContent = "Could not save."; }
  };
}

// This card updates itself: profile form drafts and credentials never enter each other's state.
function mountRdApiKey(draft, card) {
  card.innerHTML = '<h2 style="font-size:17px">Real-Debrid API key</h2><p class="muted small">Shared with TVs in this household. Saved separately from the household and from the connected account above.</p>' +
    '<p data-preview aria-label="Saved API key preview" style="font-family:ui-monospace,monospace;margin:0 0 8px"></p><label class="fl" for="rdkey">API key (paste to add or replace)</label><input id="rdkey" type="password" autocomplete="off" spellcheck="false" autocapitalize="none" maxlength="512">' +
    '<p class="row"><button type="button" class="btn primary sm" data-save disabled>Save API key</button><button type="button" class="btn sm" data-remove disabled>Remove API key</button><button type="button" class="btn sm" data-refresh>Refresh status</button></p><span class="small" data-status role="status" aria-live="polite">Loading API key status…</span>';
  const input = card.querySelector("input"), status = card.querySelector("[data-status]"), preview = card.querySelector("[data-preview]");
  const save = card.querySelector("[data-save]"), remove = card.querySelector("[data-remove]"), refresh = card.querySelector("[data-refresh]");
  const path = "/api/admin/profiles/" + draft.id + "/realdebrid/api-key";
  let revision = null, configured = false, busy = false;
  const controls = () => { save.disabled = busy || revision === null; remove.disabled = busy || revision === null || !configured; refresh.disabled = busy; input.disabled = busy; };
  const show = (result, expectedRevision = null) => {
    if (!result || result.profileId !== draft.id || !Number.isSafeInteger(result.revision) || result.revision < 0 ||
        (expectedRevision !== null && result.revision !== expectedRevision) || (revision !== null && result.revision < revision) ||
        typeof result.configured !== "boolean" || (result.configured
          ? typeof result.maskedPreview !== "string" || !/^[\\x21-\\x7e]{4}\\*{8}[\\x21-\\x7e]{4}$/.test(result.maskedPreview)
          : result.maskedPreview !== null)) throw new Error("Invalid credential status");
    revision = result.revision; configured = result.configured;
    preview.textContent = configured ? result.maskedPreview : "";
    status.textContent = configured ? "API key saved. Only the first and last 4 characters are shown." : "No API key saved.";
  };
  const load = async () => {
    if (busy) return;
    busy = true; preview.textContent = ""; controls();
    try { const result = await api(path); if (card.isConnected) show(result); }
    catch { if (card.isConnected) { revision = null; preview.textContent = ""; status.textContent = "Could not load API key status. Refresh to try again."; } }
    finally { busy = false; if (card.isConnected) controls(); }
  };
  const mutate = async (method) => {
    if (busy || revision === null) return;
    if (method === "DELETE" && !(await confirmDialog({ title: "Remove the API key?", message: "Every TV in this household loses Real-Debrid playback until a new key is saved.", confirm: "Remove API key", danger: true }))) return;
    const value = method === "PUT" ? input.value.trim() : null;
    input.value = "";
    if (method === "PUT" && !/^[\\x21-\\x7e]{16,512}$/.test(value)) { status.textContent = "Enter an API key with 16 to 512 printable non-space ASCII characters."; return; }
    busy = true; preview.textContent = ""; controls();
    try {
      const result = await api(path, { method, body: JSON.stringify(method === "PUT" ? { revision, apiKey: value } : { revision }) });
      if (card.isConnected) show(result, revision + 1);
    } catch {
      // A failed write may have reached storage. Require a fresh revision and explicit retry.
      if (card.isConnected) { revision = null; preview.textContent = ""; status.textContent = "Could not update the API key. Refresh status before trying again."; }
    } finally { busy = false; if (card.isConnected) controls(); }
  };
  save.onclick = () => mutate("PUT"); remove.onclick = () => mutate("DELETE"); refresh.onclick = load;
  void load();
}

// Category order and visibility, per kind. Rows are what the household's TVs reported, saved order first.
const KINDS = [["live", "Live TV"], ["movie", "Movies"], ["series", "TV Shows"]];
let catKind = "live";
// Which kinds' lists are open; closed by default, remembered in this browser.
let catOpen = {};
try { catOpen = JSON.parse(localStorage.getItem("ftv_cats_open") || "{}") || {}; } catch {}
const toggleCats = () => {
  catOpen = { ...catOpen, [catKind]: !catOpen[catKind] };
  try { localStorage.setItem("ftv_cats_open", JSON.stringify(catOpen)); } catch {}
};
function categoryRows(draft, reported) {
  const saved = (draft.data.categoryOrder || {})[catKind] || [];
  const seen = new Set(), rows = [];
  for (const n of [...saved, ...((reported[catKind] || {}).names || [])]) { const k = n.toLowerCase(); if (!seen.has(k)) { seen.add(k); rows.push(n); } }
  return rows;
}
function categoriesCard(draft, reported) {
  if (!draft.id) return h\`<div class="card pad muted small">Save the household and open Family TV on one of its TVs; its categories then show up here to arrange.</div>\`;
  const rows = categoryRows(draft, reported);
  const hidden = new Set((draft.data.hiddenCategories || []).map((n) => n.toLowerCase()));
  const head = h\`<h2 style="font-size:17px;margin-bottom:10px">Categories</h2><div class="row" style="margin-bottom:10px">\${KINDS.map(([k, label]) => h\`<button type="button" class="btn sm\${k === catKind ? " primary" : ""}" data-kind="\${k}">\${label}</button>\`)}</div>
    <p class="hint" style="margin:0 0 12px">Drag by the handle (or use the buttons) to order, and tick to show or hide what the TVs in this household list. Saved with the household.</p>\`;
  if (!rows.length) return h\`<div class="card pad">\${head}<p class="muted small">No categories reported yet. Open Family TV on a TV in this household and come back in a minute.</p></div>\`;
  const open = !!catOpen[catKind];
  const fold = h\`<button type="button" class="btn sm" data-catfold aria-expanded="\${String(open)}">\${(open ? "▾ " : "▸ ") + KINDS.find(([k]) => k === catKind)[1] + ": " + rows.length + (rows.length === 1 ? " category" : " categories")}</button>\`;
  if (!open) return h\`<div class="card pad">\${head}\${fold}</div>\`;
  return h\`<div class="card pad">\${head}\${fold}<div id="catlist" style="margin-top:8px">\${rows.map((n, i) => h\`<div class="row cat" data-cat="\${i}"><span class="grip" data-drag title="Drag to move" aria-hidden="true">⠿</span>
    <label><input type="checkbox" data-show="\${i}"\${hidden.has(n.toLowerCase()) ? "" : raw(" checked")}><span style="flex:1">\${n}</span></label>
    <button type="button" class="btn sm" data-top="\${i}" title="Move to top" aria-label="Move \${n} to the top">Top</button><button type="button" class="btn sm" data-up="\${i}" title="Move up" aria-label="Move \${n} up">▲</button><button type="button" class="btn sm" data-down="\${i}" title="Move down" aria-label="Move \${n} down">▼</button></div>\`)}</div></div>\`;
}

const SECTIONS = [["overview", "Overview"], ["lines", "Lines"], ["guide", "Guide"], ["playback", "Playback"], ["categories", "Categories"], ["settings", "Settings"]];
let section = "overview";

// The same thing as the draft, without how it was typed: what "unsaved changes" compares.
const snapshot = (draft) => JSON.stringify([draft.name, { ...draft.data, hiddenCategories: [...(draft.data.hiddenCategories || [])].map((n) => String(n).toLowerCase()).sort() }]);

function overviewCard(draft, tvs, ov, lineOf) {
  const lines = draft.data.sources.map((s) => ({ s, l: lineOf(s) }));
  const until = ov && draft.id ? ov.memberships[draft.id] : null;
  const owned = ov && draft.id ? ov.purchases.filter((x) => x.profile_id === draft.id && x.status === "owned").map((x) => (ov.addons.find((a) => a.id === x.addon_id) || { name: x.addon_id }).name) : [];
  return h\`<div class="card pad"><div class="cardh"><h2>TVs</h2>\${draft.id ? h\`<button type="button" class="btn sm grow" id="pairhere">Pair a TV</button>\` : ""}</div>
      \${!draft.id ? h\`<p class="muted small" style="margin:0">Save the household first, then pair its TVs.</p>\` : tvs.length ? h\`<div class="list">\${tvs.map((d) => { const i = tvInfo(d); return h\`<a class="tvrow" href="#/tvs/\${d.id}" style="padding:10px 0;min-height:56px">\${chip(i.kind, i.label, true)}<div class="tx"><div class="n">\${d.nickname}</div><div class="m">\${i.what}</div></div>\${icon("chevron", 16)}</a>\`; })}</div>\` : h\`<p class="muted small" style="margin:0">No TVs in this household yet.</p>\`}</div>
    <div class="card pad"><div class="cardh"><h2>Lines</h2><button type="button" class="btn sm grow" data-gosec="lines">Manage lines</button></div>
      \${lines.length ? h\`<div class="list">\${lines.map(({ s, l }) => h\`<div style="padding:10px 0"><strong>\${s.name || "Unnamed line"}</strong> <span class="small muted">\${l ? h\`\${leftText(l)}\${l.expire ? " · " + (l.daysLeft < 0 ? "ended " : "ends ") + fmtDay(expireDate(l) ?? Date.now()) : ""}\` : s.type === "m3u" ? "M3U link" : "expiry unknown"}</span></div>\`)}</div>\` : h\`<p class="muted small" style="margin:0">No lines on this household yet.</p>\`}</div>
    <div class="card pad"><div class="cardh"><h2>Add-ons and membership</h2><a class="small grow" href="#/insights/addons">Manage</a></div>
      \${!draft.id ? h\`<p class="muted small" style="margin:0">Available after the first save.</p>\` : !ov ? h\`<p class="muted small" style="margin:0">Loading…</p>\` : h\`<p style="margin:0 0 6px">\${until ? (until <= Date.now() ? h\`Membership <strong class="rk-bad">lapsed \${fmtDay(until)}</strong>\` : h\`Member until <strong>\${fmtDay(until)}</strong>\`) : "No membership end date"}</p>
        <p style="margin:0" class="small">\${owned.length ? "Owns: " + owned.join(", ") : "No add-ons owned yet."}</p>\`}</div>\`;
}

function settingsCard(draft, tvCount) {
  return h\`<div class="card pad"><label class="fl" for="pname">Household name</label><input id="pname" value="\${draft.name}" maxlength="60" autocomplete="off">
      <label class="fl" for="ppin">Parental PIN (optional, asked before Adult Content opens on the Categories page)</label><input id="ppin" type="password" value="\${draft.data.parentalPin}" autocomplete="new-password" inputmode="numeric">
      <label class="fl" for="psplash">Startup video</label><select id="psplash"><option value="">Family TV</option><option value="the-nook"\${draft.data.splash === "the-nook" ? raw(" selected") : ""}>The Nook (Airbnb guests)</option></select>
      <label class="chk" for="popen"><input type="checkbox" id="popen"\${draft.data.openOnStart ? raw(" checked") : ""}><span>Open when the TV turns on (each TV needs the Display over other apps permission once; its Settings page shows how)</span></label>
      <label class="chk" for="pusage"><input type="checkbox" id="pusage"\${draft.data.usageStats ? raw(" checked") : ""}><span>Usage stats (anonymous): the TVs report which screens and buttons get used, never what is watched or searched. Kept 30 days</span></label></div>
    \${draft.id ? h\`<div class="danger-zone"><h2>Danger zone</h2><p class="muted small">Deleting <strong>\${draft.name}</strong> stops its \${plural(tvCount, "TV")} from playing until they are moved to another household.</p><button type="button" class="btn danger" id="delp">Delete household</button></div>\` : ""}\`;
}

function editProfile(p, keepSection) {
  const version = ++renderVersion;
  const isCurrent = () => version === renderVersion && route.name === "households" && !!token;
  const draft = JSON.parse(JSON.stringify(p));
  let original = JSON.parse(JSON.stringify(p));
  let reported = {}, lines = null, panel = null, addTab = "existing", ov = null, baseline = null;
  // Lines whose details are open (by source id); the rest show as one row each.
  const open = new Set();
  if (!keepSection) section = draft.id ? "overview" : "settings";
  const tvsHere = () => devices.filter((d) => d.profile_id === draft.id);
  if (draft.id) api("/api/admin/profiles/" + draft.id + "/categories").then((r) => { if (!isCurrent()) return; reported = r.reported || {}; collect(); paint(); }).catch(() => {});
  api("/api/admin/lines").then(async (l) => {
    linesData = l;
    if (!isCurrent()) return;
    if (l.configured) panel = await api("/api/admin/panel").catch((e) => ({ error: e.message }));
    if (!isCurrent()) return;
    lines = l; collect(); paint();
  }).catch(() => { if (!isCurrent()) return; lines = { lines: [] }; collect(); paint(); });
  Promise.all([api("/api/admin/devices"), api("/api/admin/addons")]).then(([d, a]) => {
    if (!isCurrent()) return;
    if (Array.isArray(d.devices)) devices = d.devices;
    ov = { addons: a.addons || [], purchases: a.purchases || [], memberships: a.memberships || {} };
    collect(); paint();
  }).catch(() => {});
  const lineOf = (s) => lines && (lines.lines || []).find((l) => s.username && (l.username || "").toLowerCase() === s.username.toLowerCase());
  const moveCat = (i, to) => {
    collect();
    const rows = categoryRows(draft, reported);
    const [n] = rows.splice(i, 1);
    rows.splice(Math.max(0, Math.min(rows.length, to)), 0, n);
    draft.data.categoryOrder = { ...(draft.data.categoryOrder || {}), [catKind]: rows };
    paint();
  };
  // Drag a category row by its handle (mouse or touch); the row follows the pointer and drops between rows.
  const dragCat = (e, handle) => {
    e.preventDefault();
    const row = handle.closest("[data-cat]"), from = +row.dataset.cat;
    const els = [...document.querySelectorAll("#catlist [data-cat]")];
    const startY = e.clientY;
    let to = from;
    handle.setPointerCapture(e.pointerId);
    row.classList.add("dragging");
    handle.onpointermove = (ev) => {
      row.style.transform = "translateY(" + (ev.clientY - startY) + "px)";
      // The row whose middle the pointer is above is where it drops; past the last one, it goes last.
      const i = els.findIndex((r) => r !== row && ev.clientY < r.getBoundingClientRect().top + r.offsetHeight / 2);
      to = i < 0 ? els.length - 1 : i > from ? i - 1 : i;
      els.forEach((r, k) => (r.style.boxShadow = r === row ? "" : k === (to >= from ? to + 1 : to) ? "inset 0 2px 0 var(--amber)" : ""));
      if (to === els.length - 1 && to !== from) els[els.length - 1].style.boxShadow = "inset 0 -2px 0 var(--amber)";
      if (ev.clientY < 60) window.scrollBy(0, -12); else if (ev.clientY > innerHeight - 60) window.scrollBy(0, 12);
    };
    const end = (drop) => {
      handle.onpointermove = handle.onpointerup = handle.onpointercancel = null;
      if (drop && to !== from) moveCat(from, to); else paint();
    };
    handle.onpointerup = () => end(true);
    handle.onpointercancel = () => end(false);
  };
  const dirty = () => { if (!isCurrent()) return false; collect(); return !draft.id || snapshot(draft) !== baseline; };
  const updateBar = () => {
    const bar = $("#savebar");
    if (!bar) return;
    const d = dirty();
    bar.hidden = !d;
    const m = $("#savemsg");
    if (m) m.textContent = draft.id ? "Unsaved changes" : "New household, not saved yet";
  };
  const showSection = (k) => {
    section = k;
    document.querySelectorAll("[data-sec]").forEach((b) => { b.setAttribute("aria-selected", String(b.dataset.sec === k)); b.tabIndex = b.dataset.sec === k ? 0 : -1; });
    document.querySelectorAll("[data-panel]").forEach((s) => { s.hidden = s.dataset.panel !== k; });
  };
  const paint = () => {
    if (!isCurrent()) return;
    const focused = document.activeElement && document.activeElement.id;
    setTitle(draft.name || "New household");
    const hid = (k) => (section === k ? "" : raw(" hidden"));
    const tvs = tvsHere();
    put($("#app"), h\`<div class="wrap ed" id="ed"><div class="crumb"><button type="button" class="btn sm" id="back">← Households</button></div>
      <header class="pagehead"><div><h1>\${draft.name || "New household"}</h1><p class="sub">\${draft.id ? plural(tvs.length, "TV") + " · " + plural(draft.data.sources.length, "line") : "Fill in the sections, then save."}</p></div></header>
      <div class="tabs" role="tablist" aria-label="Household sections">\${SECTIONS.map(([k, label]) => h\`<button type="button" class="tab" role="tab" id="tab-\${k}" data-sec="\${k}" aria-controls="sec-\${k}" aria-selected="\${String(section === k)}" tabindex="\${section === k ? 0 : -1}">\${label}</button>\`)}</div>
      <section id="sec-overview" class="stack" role="tabpanel" aria-labelledby="tab-overview" data-panel="overview"\${hid("overview")}>\${overviewCard(draft, tvs, ov, lineOf)}</section>
      <section id="sec-lines" class="stack" role="tabpanel" aria-labelledby="tab-lines" data-panel="lines"\${hid("lines")}>\${linesCard(draft, lines, panel, lineOf, open, addTab)}</section>
      <section id="sec-guide" class="stack" role="tabpanel" aria-labelledby="tab-guide" data-panel="guide"\${hid("guide")}>\${guidesCard(draft.data, tvs)}</section>
      <section id="sec-playback" class="stack" role="tabpanel" aria-labelledby="tab-playback" data-panel="playback"\${hid("playback")}>\${draft.id ? h\`<div class="card pad" id="plus-card"></div>\` : ""}\${debridCard(draft)}\${draft.id ? h\`<div class="card pad" id="rd-api-key"></div>\` : h\`<div class="card pad muted small">Save the household to turn on Family TV+ and add a Real-Debrid API key.</div>\`}</section>
      <section id="sec-categories" class="stack" role="tabpanel" aria-labelledby="tab-categories" data-panel="categories"\${hid("categories")}>\${categoriesCard(draft, reported)}</section>
      <section id="sec-settings" class="stack" role="tabpanel" aria-labelledby="tab-settings" data-panel="settings"\${hid("settings")}>\${settingsCard(draft, tvs.length)}</section>
      <div class="sav"><div class="savebar" id="savebar" role="region" aria-label="Save changes" hidden><span class="msg" id="savemsg" role="status">Unsaved changes</span><span id="perr" class="err small" role="alert"></span>
        <button type="button" class="btn" id="discard">Discard</button><button type="button" class="btn primary" id="save">Save</button></div></div></div>\`);
    if (draft.id) { mountPlus(draft, $("#plus-card")); mountRdApiKey(draft, $("#rd-api-key")); }
    document.querySelectorAll("[data-sec]").forEach((b) => (b.onclick = () => showSection(b.dataset.sec)));
    document.querySelectorAll("[data-gosec]").forEach((b) => (b.onclick = () => showSection(b.dataset.gosec)));
    const tablist = $('[role="tablist"]');
    if (tablist) tablist.onkeydown = (e) => {
      const i = SECTIONS.findIndex(([k]) => k === section), step = e.key === "ArrowRight" ? 1 : e.key === "ArrowLeft" ? -1 : 0;
      if (!step) return;
      e.preventDefault(); const k = SECTIONS[(i + step + SECTIONS.length) % SECTIONS.length][0]; showSection(k); $("#tab-" + k).focus();
    };
    if ($("#pairhere")) $("#pairhere").onclick = () => run(() => openPairDialog(undefined, draft.id));
    $("#adds").onclick = () => {
      collect();
      const id = crypto.randomUUID();
      draft.data.sources.push({ id, type: "xtream", name: "Line " + (draft.data.sources.length + 1) });
      open.add(id);
      paint();
    };
    document.querySelectorAll("[data-editsrc]").forEach((b) => (b.onclick = () => {
      const row = b.closest("[data-src]"), fields = row.querySelector(".lfields"), id = row.querySelector('[name="id"]').value;
      fields.hidden = !fields.hidden;
      if (fields.hidden) open.delete(id); else open.add(id);
      b.textContent = fields.hidden ? "Edit" : "Close";
      b.setAttribute("aria-expanded", String(!fields.hidden));
    }));
    document.querySelectorAll("[data-addtab]").forEach((b) => (b.onclick = () => { collect(); addTab = b.dataset.addtab; paint(); }));
    document.querySelectorAll("[data-rm]").forEach((b) => (b.onclick = () => { collect(); draft.data.sources.splice(+b.closest("[data-src]").dataset.src, 1); paint(); }));
    $("#back").onclick = () => go("/households");
    if ($("#rdoff")) $("#rdoff").onclick = () => run(async () => {
      if (!(await confirmDialog({ title: "Disconnect Real-Debrid?", message: h\`Every TV in <strong>\${draft.name}</strong> loses the connected Real-Debrid account.\`, confirm: "Disconnect", danger: true }))) return;
      collect();
      await api("/api/admin/profiles/" + draft.id + "/realdebrid", { method: "DELETE" });
      draft.realDebrid = null;
      toast("Real-Debrid disconnected.");
      paint();
    });
    if ($("#useline")) $("#useline").onclick = () => {
      collect();
      const l = (lines.lines || []).find((x) => x.username === $("#pickline").value);
      if (!l) return;
      draft.data.sources.push({ id: crypto.randomUUID(), type: "xtream", name: l.name, serverUrls: l.serverUrls, username: l.username, password: MASK, copyOf: l.username });
      paint();
    };
    if ($("#pncreate")) $("#pncreate").onclick = () => run(async () => {
      const packageId = $("#pnpkg").value, m = +$("#pnmon").value;
      if (!packageId) return;
      if (!(await confirmDialog({ title: "Create a new line?", message: h\`A new \${plural(m, "month")} line (\${$("#pnpkg").selectedOptions[0].textContent}) for <strong>\${draft.name}</strong>. This uses panel credits.\`, confirm: "Create line" }))) return;
      collect();
      $("#pncreate").disabled = true; $("#plmsg").textContent = "Creating the line…";
      try {
        const r = await api("/api/admin/lines/new", { method: "POST", body: JSON.stringify({ profileId: draft.id, packageId, months: m, name: $("#pnname").value }) });
        if (!isCurrent()) return;
        if (!r.ok) { $("#pncreate").disabled = false; put($("#plmsg"), h\`<span class="err">\${r.error}</span> Link: \${r.url}\`); return; }
        draft.data.sources.push(r.source);
        lines = await api("/api/admin/lines");
        panel = await api("/api/admin/panel").catch((e) => ({ error: e.message }));
        if (!isCurrent()) return;
        paint();
        put($("#plmsg"), h\`<span class="ok">Line \${r.username} created and saved to this household.</span>\`);
        refreshCredits();
      } catch (e) { if (!isCurrent()) return; $("#pncreate").disabled = false; put($("#plmsg"), h\`<span class="err">\${e.message}</span>\`); }
    });
    document.querySelectorAll("[data-kind]").forEach((b) => (b.onclick = () => { collect(); catKind = b.dataset.kind; paint(); }));
    document.querySelectorAll("[data-catfold]").forEach((b) => (b.onclick = () => { collect(); toggleCats(); paint(); }));
    document.querySelectorAll("[data-drag]").forEach((hd) => (hd.onpointerdown = (e) => dragCat(e, hd)));
    document.querySelectorAll("[data-top]").forEach((b) => (b.onclick = () => moveCat(+b.dataset.top, 0)));
    document.querySelectorAll("[data-up]").forEach((b) => (b.onclick = () => moveCat(+b.dataset.up, +b.dataset.up - 1)));
    document.querySelectorAll("[data-down]").forEach((b) => (b.onclick = () => moveCat(+b.dataset.down, +b.dataset.down + 1)));
    if ($("#delp")) $("#delp").onclick = () => run(async () => {
      const n = tvsHere().length;
      if (!(await confirmDialog({ title: "Delete " + draft.name + "?", message: h\`<strong>\${draft.name}</strong> is deleted for good, with its lines and settings. \${n ? plural(n, "TV") + " on it stop" + (n === 1 ? "s" : "") + " playing until moved to another household." : "No TV is on it."}\`, confirm: "Delete household", danger: true }))) return;
      await api("/api/admin/profiles/" + draft.id, { method: "DELETE" });
      guard = null;
      toast(draft.name + " was deleted.");
      if (isCurrent()) go("/households");
    });
    $("#discard").onclick = () => run(async () => {
      if (!(await confirmDialog({ title: "Discard your changes?", message: "The household goes back to how it was when you last saved.", confirm: "Discard changes", danger: true }))) return;
      if (isCurrent()) editProfile(original, true);
    });
    $("#save").onclick = async () => {
      collect();
      const btn = $("#save");
      btn.disabled = true;
      try {
        const r = await api(draft.id ? "/api/admin/profiles/" + draft.id : "/api/admin/profiles", { method: draft.id ? "PUT" : "POST", body: JSON.stringify({ name: draft.name, data: draft.data }) });
        if (!isCurrent()) return;
        toast("Saved");
        original = JSON.parse(JSON.stringify(draft));
        baseline = snapshot(draft);
        if (!draft.id && r && r.id) { guard = null; section = "overview"; return go("/households/" + r.id); }
        // The form is drawn again, so a key typed into the API key box (never part of a save) is cleared.
        paint();
      } catch (e) { if (!isCurrent()) return; $("#perr").textContent = e.message; toast("Couldn't save: " + e.message, "error"); }
      finally { if (isCurrent()) btn.disabled = false; }
    };
    const form = $("#ed");
    form.oninput = form.onchange = () => updateBar();
    if (baseline !== null) updateBar();
    if (focused && $("#" + focused) && $("#" + focused).focus) $("#" + focused).focus();
  };
  const collect = () => {
    if (!isCurrent()) return;
    if (!$("#pname")) return;
    draft.name = $("#pname").value;
    draft.data.parentalPin = $("#ppin").value || undefined;
    draft.data.splash = $("#psplash").value || undefined;
    draft.data.openOnStart = $("#popen").checked || undefined;
    draft.data.usageStats = $("#pusage").checked || undefined;
    draft.data.extraGuides = $("#xg").value.split(/\\s+/).filter(Boolean);
    const pins = {};
    for (const line of $("#gp").value.split("\\n")) {
      const at = line.lastIndexOf("=");
      if (at > 0 && line.slice(at + 1).trim()) pins[line.slice(0, at).trim()] = line.slice(at + 1).trim();
    }
    draft.data.guidePins = pins;
    // Hidden names of the kind on screen are re-read from the checkboxes; other kinds' stay as they were.
    const rows = categoryRows(draft, reported);
    if (document.querySelector("[data-show]")) {
      const onScreen = new Set(rows.map((n) => n.toLowerCase()));
      const kept = (draft.data.hiddenCategories || []).filter((n) => !onScreen.has(n.toLowerCase()));
      document.querySelectorAll("[data-show]").forEach((c) => { if (!c.checked) kept.push(rows[+c.dataset.show]); });
      draft.data.hiddenCategories = kept;
    }
    document.querySelectorAll("[data-src]").forEach((el) => {
      const g = (n) => el.querySelector('[name="' + n + '"]').value.trim();
      const s = draft.data.sources[+el.dataset.src];
      Object.assign(s, { id: g("id"), name: g("name"), type: g("type"), username: g("username") || undefined, password: g("password") || undefined,
        serverUrls: g("serverUrls").split(/\\s+/).filter(Boolean), m3uUrl: g("m3uUrl") || undefined, epgUrl: g("epgUrl") || undefined, sorterUrl: g("sorterUrl") || undefined, copyOf: g("copyOf") || undefined });
    });
  };
  guard = dirty;
  paint();
  // What the page shows first is the saved state; later edits are measured against it.
  collect();
  baseline = snapshot(draft);
  updateBar();
}

// ---------- the shell's actions ----------

Object.assign(ACTS, {
  signout: () => { token = null; verdicts = {}; try { localStorage.removeItem("ftv_admin"); } catch {} closeDrawer(true); guard = null; askToken(); },
  "add-menu": (t) => { if (menuOpen) closeMenu(); else openMenu(t); },
  "add-pair": () => { closeMenu(); return run(() => openPairDialog(undefined, route.name === "households" && route.id && route.id !== "new" ? route.id : undefined)); },
  "add-household": () => { closeMenu(); go("/households/new"); },
  "add-line": () => { closeMenu(); return run(() => openNewLine(route.name === "households" && route.id && route.id !== "new" ? route.id : undefined)); },
});

// Quietly brings the list on screen up to date, without touching a form, a drawer or a dialog.
async function refreshTick() {
  if (!token || document.hidden || dialogOpen() || menuOpen) return;
  const a = document.activeElement;
  if (a && /^(INPUT|TEXTAREA|SELECT)$/.test(a.tagName)) return;
  const name = route.name, v = renderVersion;
  if (name !== "home" && !(name === "tvs" && pageShown === "tvs")) return;
  try {
    if (name === "home") { const r = await loadHome(); if (stale(v, "home") || dialogOpen()) return; takeHome(r); paintHome(); }
    else { const d = await api("/api/admin/devices"); if (stale(v, "tvs") || dialogOpen()) return; devices = d.devices || devices; patchTvs(); if (drawerState) paintDrawerData(); }
  } catch {}
}

const focusables = (root) => [...root.querySelectorAll("a[href],button:not([disabled]),input:not([disabled]):not([type=hidden]),select:not([disabled]),textarea:not([disabled]),summary")].filter((x) => x.offsetParent !== null);
function trapTab(e, root) {
  const f = focusables(root);
  if (!f.length) return;
  const first = f[0], last = f[f.length - 1];
  if (e.shiftKey && (document.activeElement === first || !root.contains(document.activeElement))) { e.preventDefault(); last.focus(); }
  else if (!e.shiftKey && (document.activeElement === last || !root.contains(document.activeElement))) { e.preventDefault(); first.focus(); }
}

// ---- boot ----
document.addEventListener("click", (e) => {
  const t = e.target && e.target.closest ? e.target.closest("[data-act]") : null;
  if (menuOpen && !(t && t.dataset.act === "add-menu")) closeMenu();
  if (e.target && e.target.hasAttribute && e.target.hasAttribute("data-dlg-scrim")) return cancelDialog();
  const d = e.target && e.target.closest ? e.target.closest("[data-dlg]") : null;
  if (d && d.dataset.dlg === "cancel") return cancelDialog();
  if (!t) return;
  const fn = ACTS[t.dataset.act];
  if (fn) { e.preventDefault(); run(() => fn(t, e)); }
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") { if (dialogOpen()) cancelDialog(); else if (menuOpen) closeMenu(); else if (drawerState) ACTS["close-drawer"](); return; }
  if (e.key === "Tab") { const box = dialogOpen() ? $(".dlg") : drawerState ? $("#drawer") : null; if (box) trapTab(e, box); }
  if (menuOpen && (e.key === "ArrowDown" || e.key === "ArrowUp")) {
    const items = [...document.querySelectorAll("#menu-root button")], i = items.indexOf(document.activeElement);
    e.preventDefault(); items[(i + (e.key === "ArrowDown" ? 1 : -1) + items.length) % items.length].focus();
  }
});
document.addEventListener("input", (e) => { if (e.target && e.target.id === "tvq") { tvQuery = e.target.value; patchTvs(); } });
addEventListener("hashchange", () => handleRoute());
addEventListener("beforeunload", (e) => { if (guard && guard()) { e.preventDefault(); e.returnValue = ""; } });
setInterval(refreshTick, 30000);
renderNav();
if (token) { refreshCredits(); handleRoute(true); } else askToken();
</script>
</body>
</html>`;
