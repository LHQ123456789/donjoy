import assert from 'node:assert/strict'
const origin='http://127.0.0.1:'+(process.env.DONJOY_WEB_PORT||5173)
async function read(path,status=200){
 const r=await fetch(origin+'/api'+path,{signal:AbortSignal.timeout(10000)})
 const id=r.headers.get('x-request-id')
 console.log(r.status,path,'requestId='+id)
 assert.equal(r.status,status)
 assert.ok(id)
 const body=await r.json()
 if(status===200)assert.equal(body.success,true)
 return body
}
const html=await (await fetch(origin)).text()
assert.ok(html.includes('动享'))
for(const [,asset] of html.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)){
 assert.ok((await fetch(origin+asset)).ok,asset)
}
console.log('demoLogin='+(await read('/user/options')).data.demoLogin)
const venues=await read('/venues')
assert.ok(venues.total>0,'请检查演示数据')
const venue=(await read('/venues/'+venues.data[0].id)).data
const nearby=await read('/venues/nearby?longitude='+venue.longitude+'&latitude='+venue.latitude+'&radiusMeters=6000')
assert.ok(nearby.data.some(v=>v.id===venue.id))
const tomorrow=new Date(Date.now()+32*3600000).toISOString().slice(0,10)
const path='/venues/'+venue.id+'/slots?date='+tomorrow
let stock
for(let i=0;i<10;i++){
 stock=await read(path)
 if(stock.total>0)break
 await new Promise(resolve=>setTimeout(resolve,500))
}
assert.ok(stock.total>0 && stock.data.every(s=>s.priceCents===1400))
await read('/orders',401)
console.log('通过。场馆数',venues.total,'首馆次日时段数',stock.total)
