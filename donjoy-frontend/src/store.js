// 后端业务时间固定为北京时间。仅做视图转换，订单与库存由服务端裁决。
export const hour=3600000, fee=1400;
export const two=n=>String(n).padStart(2,'0');
export const cnDate=(at=Date.now())=>new Date(at+hour*8).toISOString().slice(0,10);
export const fromDay=(date,h=0)=>Date.parse(date+"T"+two(h)+":00:00+08:00");
export const dayPlus=n=>cnDate(Date.now()+n*24*hour);
export const slotName=s=>s.court+" 号场  "+two(s.h)+":00–"+two(s.h+1)+":00";
export const slotId=s=>String(s.id);
export const amount=n=>"¥"+(n/100).toFixed(2);
export const dayName=d=>"周"+"日一二三四五六"[new Date(d+'T12:00:00+08:00').getUTCDay()];
export const prettyDay=d=>d.slice(5,7)+"月"+d.slice(8)+"日 "+dayName(d);
export const clock=t=>new Date(t+hour*8).toISOString().slice(11,16);
export const escapeHtml=value=>String(value??'').replace(/[&<>"']/g,ch=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]));
const at=value=>Date.parse(value+'+08:00');
export function slot(s){
 return {...s,h:s.startHour,court:s.courtNo,price:s.priceCents,refunded:s.status==='REFUNDED',
  refunding:s.status==='REFUNDING',until:at(s.refundDeadline)};
}
export function order(o){
 return {...o,id:String(o.id),date:o.playDate,venue:o.venueId,created:at(o.createdAt),
  until:at(o.payDeadline),total:o.totalCents,items:o.items.map(slot),
  state:o.status==='PENDING'?'pending':o.status==='CLOSED'?'closed':'paid'};
}
export function eligible(s,now=Date.now()){
 return (s.status==='AVAILABLE'||s.status==='HELD'||(s.status==='BOOKED'&&s.refundable)) && now<=s.until;
}
export function existingOrder(ids,orders){
 const selected=new Set(ids);
 return orders.find(o=>o.items.some(i=>selected.has(i.slotId)&&['HELD','BOOKED','REFUNDING'].includes(i.status)));
}
export function inventory(s,orders){
 if(!s)return 'sold';
 if(s.bookable && s.status==='AVAILABLE')return 'free';
 if(s.status==='PAST')return 'past';
 if(s.status==='HELD')return 'held';
 if(s.status==='REFUNDING')return 'returning';
 if(s.status==='BOOKED' && orders.some(o=>o.items.some(i=>i.slotId===s.id && i.status==='BOOKED')))return 'mine';
 return 'sold';
}
export function stateOf(o,now=Date.now()){
 if(o.state==='pending'&&now>=o.until)return 'checking';
 if(o.state!=='paid')return o.state;
 const active=o.items.filter(i=>!i.refunded);
 if(!active.length)return 'refunded';
 if(active.some(i=>i.refunding))return 'refunding';
 if(active.every(i=>i.status==='COMPLETED'||fromDay(o.date,i.h+1)<=now))return 'done';
 if(active.some(i=>fromDay(o.date,i.h)<=now && fromDay(o.date,i.h+1)>now))return 'using';
 return 'booked';
}
