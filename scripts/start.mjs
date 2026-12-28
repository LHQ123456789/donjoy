// 使用 Node 内置模块托管构建后的前端，Java 进程单独运行。仅供本机演示。
import http from 'node:http'
import {createServer as tcp} from 'node:net'
import {existsSync,createReadStream} from 'node:fs'
import {spawn} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {resolve,extname,join} from 'node:path'
import {setTimeout as delay} from 'node:timers/promises'

const root=fileURLToPath(new URL('../',import.meta.url))
const backend=resolve(root,'donjoy-backend'), dist=resolve(root,'donjoy-frontend/dist')
const host='127.0.0.1', web=Number(process.env.DONJOY_WEB_PORT||5173), api=Number(process.env.DONJOY_API_PORT||8081)
const demo=process.argv.includes('--demo')
const jar='target/donjoy-backend.jar'
if(!existsSync(resolve(backend,jar)) || !existsSync(resolve(dist,'index.html')))throw Error('请先构建后端 JAR 和前端 dist，详见 README。')
if(web===api || ![web,api].every(n=>Number.isInteger(n)&&n>0&&n<65536))throw Error('前后端端口必须有效且不同')
for(const port of [web,api]) await new Promise((ok,fail)=>{
 const guard=tcp()
 guard.once('error',()=>fail(Error('端口 '+port+' 被占用，请修改 DONJOY_WEB_PORT 或 DONJOY_API_PORT。')))
 guard.listen(port,host,()=>guard.close(ok))
})
const origin='http://'+host+':'+web
const mime={'.html':'text/html; charset=utf-8','.css':'text/css; charset=utf-8','.svg':'image/svg+xml','.js':'text/javascript; charset=utf-8'}
const proxy=http.createServer((req,res)=>{
 const fail=(status,text)=>{if(!res.headersSent)res.writeHead(status,{'Content-Type':'text/plain; charset=utf-8'});res.end(text)}
 if(req.headers.host!==host+':'+web || (req.headers.origin && req.headers.origin!==origin))return fail(403,'请使用 '+origin)
 if(req.url.startsWith('/api/')){
  const headers={}
  for(const name of ['authorization','content-type','x-donjoy-demo','accept'])if(req.headers[name])headers[name]=req.headers[name]
  const up=http.request({host,port:api,path:req.url.slice(4),method:req.method,headers},reply=>{
   const out={'Content-Type':reply.headers['content-type']||'application/json','Cache-Control':'no-store'}
   if(reply.headers['x-request-id'])out['X-Request-Id']=reply.headers['x-request-id']
   res.writeHead(reply.statusCode,out)
   reply.pipe(res)
  })
  up.setTimeout(15000,()=>up.destroy())
  up.on('error',()=>fail(502,'动享后端暂不可用'))
  req.pipe(up)
  return
 }
 const path=req.url.split('?')[0]
 if(!['GET','HEAD'].includes(req.method)||!/^\/(index\.html|favicon\.svg|assets\/[\w.-]+\.(js|css|svg))?$/.test(path))return fail(404,'Not found')
 const file=join(dist,path==='/'?'index.html':path)
 const stream=createReadStream(file)
 stream.on('open',()=>{res.setHeader('Content-Type',mime[extname(file)]);stream.pipe(res)})
 stream.on('error',()=>fail(404,'Not found'))
})
const java=process.env.JAVA_HOME?join(process.env.JAVA_HOME,'bin','java'):'java'
const app=spawn(java,['-Dfile.encoding=UTF-8','-jar',jar,'--spring.profiles.active=local','--server.address='+host,
 '--server.port='+api,'--donjoy.mock-sms=true','--donjoy.demo-login='+demo,'--donjoy.http-log=true',
 '--donjoy.slots.auto-publish=true','--logging.file.name=logs/donjoy.log'],{cwd:backend,stdio:'inherit',windowsHide:true})
let stopping=false
function stop(code){
 if(stopping)return
 stopping=true
 process.exitCode=code
 proxy.close()
 proxy.closeAllConnections()
 if(app.pid && app.exitCode===null)app.kill()
}
app.on('error',err=>{console.error('Java 启动失败',err.code);stop(1)})
app.on('exit',()=>{if(!stopping){console.error('后端已退出，请检查 donjoy-backend/logs/donjoy.log');stop(1)}})
process.on('SIGINT',()=>stop(0))
process.on('SIGTERM',()=>stop(0))
proxy.on('error',err=>{console.error(err.message);stop(1)})
for(let i=0;i<90&&!stopping;i++){
 try{
  const result=await fetch('http://'+host+':'+api+'/venues?size=1',{signal:AbortSignal.timeout(1500)})
  const body=await result.json()
  if(result.ok && body.success && !stopping){
   proxy.listen(web,host,()=>console.log('Donjoy ready  '+origin+'   Ctrl+C 停止'))
   break
  }
  console.error('场馆查询失败，请检查数据库连接和建表步骤。');stop(1)
 }catch{await delay(500)}
 if(i===89){console.error('等待动享后端超时。');stop(1)}
}
