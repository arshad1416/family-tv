import { runInNewContext } from 'node:vm';
import { describe, expect, it } from 'vitest';
import { ADMIN_PAGE } from '../src/admin-page';
const settle=async()=>{for(let i=0;i<40;i++)await Promise.resolve();};
// What each endpoint answers, for requests the test lets through.
const data=(path:string):any=>path.endsWith('/verdicts')?{OK:{label:'Working',advice:'',severity:0}}:path.includes('/devices')?{devices:[]}:path.includes('/profiles')?{profiles:[]}:path.endsWith('/panel')?{configured:false}:path.includes('/lines')?{configured:false,lines:[]}:path.includes('/addons')?{addons:[],purchases:[],memberships:{}}:path.includes('/usage')?{days:30,daily:[],top:[],perDevice:[],failures:[],crashes:[],statsOff:[]}:{};
function mount() {
  const nodes:any={}; const node=(s:string)=>nodes[s]??=({innerHTML:'',value:'',textContent:'',hidden:false,dataset:{},classList:{toggle(){}},setAttribute(){},appendChild(){},focus(){},querySelector:()=>null,querySelectorAll:()=>[]});
  const listeners:Record<string,()=>unknown>={};
  const pending:{path:string,resolve:(v:any)=>void,reject:(e:any)=>void}[]=[];
  const location={origin:'https://portal.test',hash:''};
  const context:any={location,history:{replaceState(_:unknown,__:unknown,h:string){location.hash=h;}},document:{querySelector:node,querySelectorAll:()=>[],addEventListener(){},body:{classList:{toggle(){}}},activeElement:null,hidden:false,title:''},
    addEventListener:(ev:string,fn:()=>unknown)=>{listeners[ev]=fn;},localStorage:{getItem:()=> 'admin',setItem(){},removeItem(){}},setInterval(){},setTimeout,clearTimeout,innerWidth:1280,crypto:{randomUUID:()=>'id'},
    fetch:(path:string)=>new Promise((resolve,reject)=>pending.push({path,resolve:(d:any)=>resolve({ok:true,status:200,json:async()=>d}),reject})),console};
  runInNewContext(ADMIN_PAGE.match(/<script>([\s\S]*?)<\/script>/)![1],context);
  // The browser fires hashchange when the address changes; the page's handler does the rest.
  const go=(hash:string)=>{location.hash=hash;void listeners.hashchange();};
  const answer=(list=pending.splice(0))=>list.forEach(p=>p.resolve(data(p.path)));
  return {nodes,pending,go,answer};
}
// The first request of a fresh page is the verdict list; let it through and leave the page's own requests waiting.
async function started(){const h=mount();h.pending.splice(0).filter(p=>p.path.endsWith('/verdicts')).forEach(p=>p.resolve(data(p.path)));await settle();return h;}
describe('admin navigation',()=>{
  it.each(['','tvs','lines','insights/addons'])('ignores delayed #/%s content after switching to households',async(route)=>{
    const h=await started();
    if(route){h.go('#/'+route);await settle();}
    const old=h.pending.splice(0);
    h.go('#/households');await settle();h.answer();await settle();
    const current=h.nodes['#app'].innerHTML;expect(current).toContain('New household');
    h.answer(old);await settle();
    expect(h.nodes['#app'].innerHTML).toBe(current);
  });
  it('ignores an obsolete request error after switching routes',async()=>{
    const h=await started();const old=h.pending.splice(0);
    h.go('#/households');await settle();h.answer();await settle();const current=h.nodes['#app'].innerHTML;
    old.forEach(p=>p.reject(new Error('old request failed')));await settle();expect(h.nodes['#app'].innerHTML).toBe(current);
  });
  it('ignores an older refresh within the same route',async()=>{
    const h=await started();const old=h.pending.splice(0);
    h.go('#/');await settle();h.answer();await settle();
    const current=h.nodes['#app'].innerHTML;
    old.forEach(p=>p.resolve(p.path.endsWith('/devices')?{devices:[]}:p.path.endsWith('/profiles')?{profiles:[{id:'stale',name:'Stale profile'}]}:data(p.path)));await settle();
    expect(h.nodes['#app'].innerHTML).toBe(current);expect(current).not.toContain('Stale profile');
  });
  it('ignores delayed households after switching to TVs',async()=>{
    const h=await started();h.answer();await settle();
    h.go('#/households');await settle();const old=h.pending.splice(0);
    h.go('#/tvs');await settle();h.answer();await settle();const current=h.nodes['#app'].innerHTML;
    old.forEach(p=>p.resolve(p.path.endsWith('/profiles')?{profiles:[{id:'stale',name:'Stale profile',data:{sources:[]}}]}:data(p.path)));await settle();expect(h.nodes['#app'].innerHTML).toBe(current);expect(current).toContain('Pair a TV');
  });
  it('shows a retry card, not a blank page, when a page cannot load',async()=>{
    const h=await started();h.pending.splice(0).forEach(p=>p.reject(new Error('portal is down')));await settle();
    expect(h.nodes['#app'].innerHTML).toContain('portal is down');expect(h.nodes['#app'].innerHTML).toContain('Retry');
  });
  it('escapes names the portal returns',async()=>{
    const h=await started();h.go('#/households');await settle();
    h.pending.splice(0).forEach(p=>p.resolve(p.path.endsWith('/profiles')?{profiles:[{id:'a1',name:'<img src=x onerror=alert(1)>',data:{sources:[]}}]}:data(p.path)));await settle();
    expect(h.nodes['#app'].innerHTML).toContain('&lt;img src=x onerror=alert(1)&gt;');expect(h.nodes['#app'].innerHTML).not.toContain('<img');
  });
});
