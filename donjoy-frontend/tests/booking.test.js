import test from 'node:test';
import assert from 'node:assert/strict';
import { slot, order, stateOf, inventory, existingOrder, eligible, amount, escapeHtml } from '../src/store.js';
import { session, pages, commit, pending, get } from '../src/api.js';

const cell={id:123,courtNo:3,startHour:19,status:'AVAILABLE',bookable:true,priceCents:1400,refundDeadline:'2030-01-01T18:00:00'};
const raw={id:7,venueName:'西电',status:'PAID',totalCents:2800,playDate:'2030-01-01',
 createdAt:'2029-12-31T09:00:00',payDeadline:'2029-12-31T09:05:00',
 items:[{...cell,id:9,slotId:123,status:'BOOKED',refundable:true},{...cell,id:10,slotId:124,status:'REFUNDED'}]};
const intent={path:'/orders',body:{requestId:'test-001',slotIds:[123]}};
function setup(t,handler){
 const data=new Map();
 globalThis.sessionStorage={getItem:k=>data.get(k)||null,setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)};
 t.mock.method(globalThis,'fetch',handler);
}
const ok=(data,total)=>Response.json({success:true,data,total});

test('场次和退款明细使用不同的编号，严格按服务端库存展示',()=>{
 const s=slot(cell), o=order(raw);
 assert.equal(s.id,123);assert.equal(o.items[0].id,9);assert.equal(o.items[0].slotId,123);
 assert.equal(inventory(s,[]),'free');
 assert.equal(inventory({...s,bookable:false,status:'BOOKED'},[o]),'mine');
 assert.equal(inventory({...s,bookable:false,status:'BOOKED'},[]),'sold');
 assert.equal(inventory({...s,bookable:false,status:'REFUNDING'},[]),'returning');
 assert.equal(inventory(undefined,[]),'sold');
 assert.equal(amount(o.total),'¥28.00');
 assert.equal(escapeHtml('<img>'), '&lt;img&gt;');
});
test('仅将自己的有效占位识别为重复预约，排除历史退款及已取消明细',()=>{
 const o=order(raw);
 assert.equal(existingOrder([122,123],[o]).id,'7');
 assert.equal(existingOrder([124],[o]),undefined);
 assert.equal(existingOrder([123],[order({...raw,items:[{...raw.items[0],status:'CANCELLED'}]})]),undefined);
});
test('北京时间正好提前一小时可退，后端明确拒绝时不允许退',()=>{
 const o=order(raw),cut=Date.parse('2030-01-01T10:00:00Z');
 assert.ok(eligible(o.items[0],cut));assert.ok(!eligible(o.items[0],cut+1));
 assert.ok(!eligible({...o.items[0],refundable:false},cut-1));assert.ok(!eligible(o.items[1],cut));
 assert.equal(stateOf(o,cut),'booked');assert.equal(stateOf(o,cut+3600000),'using');
 assert.equal(stateOf(o,cut+7200000),'done');
 assert.equal(stateOf(order({...raw,status:'PENDING'}),cut),'checking');
 assert.equal(stateOf(order({...raw,items:[{...cell,status:'REFUNDING'}]}),cut),'refunding');
});
test('携带登录凭证按分页读取，重复行只展示一次',async t=>{
 setup(t,(url,opt)=>{
  assert.equal(opt.headers.Authorization,'Bearer sample');
  return url.endsWith('page=1')?ok([{id:1},{id:2}],4):ok([{id:2},{id:3}],4);
 });
 session.token='sample';assert.deepEqual((await pages('/orders',2)).map(o=>o.id),[1,2,3]);
});
test('下单响应丢失后自动按同一请求号找回，不重复创建',async t=>{
 const paths=[];setup(t,(url,opt)=>{
  paths.push(url);if(opt.method==='POST')throw Error('lost');
  return ok(raw);
 });
 assert.equal((await commit(1,intent)).id,7);
 assert.deepEqual(paths,['/api/orders','/api/orders/by-request/test-001']);assert.equal(pending(1),null);
});
test('未能核实结果时跨刷新保留原操作，同一用户不能另起新请求',async t=>{
 let offline=true;setup(t,(_,opt)=>{
  if(offline)throw Error('offline');assert.deepEqual(JSON.parse(opt.body),intent.body);return ok(raw);
 });
 await assert.rejects(commit(1,intent));assert.deepEqual(pending(1),intent);assert.equal(pending(2),null);
 await assert.rejects(commit(1,{...intent,body:{requestId:'other'}}),/先核对/);
 offline=false;await commit(1,pending(1));assert.equal(pending(1),null);
});
test('区分登录失效、抢订冲突和后台故障',async t=>{
 let status=401;setup(t,()=>Response.json({success:false,errorCode:'SLOT_UNAVAILABLE'},{status}));
 await assert.rejects(get('/orders'),/登录已失效/);
 status=409;await assert.rejects(commit(1,intent),e=>e.code==='SLOT_UNAVAILABLE'&&!e.uncertain);
 assert.equal(pending(1),null);
 status=503;await assert.rejects(commit(1,intent),e=>e.uncertain);assert.deepEqual(pending(1),intent);
});
