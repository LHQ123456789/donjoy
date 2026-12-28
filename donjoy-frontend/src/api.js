// 仅保存标签页的登录令牌和待核对请求，刷新时重新从后端获取场次及订单。
export class ApiError extends Error {
 constructor(message,status=0,code=''){
  super(message);this.status=status;this.code=code;this.uncertain=!status||status>=500;
 }
}
export const session={
 get token(){return sessionStorage.getItem('donjoy.token')},
 set token(value){if(value)sessionStorage.setItem('donjoy.token',value);else sessionStorage.removeItem('donjoy.token')}
};
export async function request(path,body,ms=8000){
 const abort=new AbortController(),timeout=setTimeout(()=>abort.abort(),ms);
 const headers={Accept:'application/json'};
 try{
  if(session.token)headers.Authorization='Bearer '+session.token;
  if(body!==undefined)headers['Content-Type']='application/json';
  if(path==='/user/local-demo')headers['X-Donjoy-Demo']='local';
  const response=await fetch('/api'+path,{method:body===undefined?'GET':'POST',headers,
   cache:'no-store',body:JSON.stringify(body),signal:abort.signal});
  const envelope=await response.json().catch(()=>null);
  if(!response.ok||!envelope?.success){
   const reason=response.status===401?'登录已失效，请重新登录':envelope?.errorMsg||'暂时无法获取数据，请稍后重试';
   const error=new ApiError(reason,envelope?response.status:(response.ok?0:response.status),envelope?.errorCode);
   error.requestId=response.headers.get('X-Request-Id');
   throw error;
  }
  return envelope;
 }catch(error){
  if(error instanceof ApiError)throw error;
  throw new ApiError(abort.signal.aborted?'请求超时':'无法连接后端服务');
 }finally{clearTimeout(timeout)}
}
export const get=async path=>(await request(path)).data;
export const post=async (path,body={})=>(await request(path,body)).data;
export async function pages(path,size=200){
 let rows=[],page=1;
 while(true){
  const r=await request(path+(path.includes('?')?'&':'?')+'size='+size+'&page='+page++);
  rows.push(...r.data);
  if(!r.data.length||rows.length>=r.total)return [...new Map(rows.map(v=>[v.id,v])).values()];
 }
}
export const intentKey=uid=>'donjoy.pending.'+uid;
export function pending(uid){return uid?JSON.parse(sessionStorage.getItem(intentKey(uid))||'null'):null}
export async function commit(uid,intent){
 const key=intentKey(uid);
 const active=pending(uid);
 if(active&&JSON.stringify(active)!==JSON.stringify(intent))throw new ApiError('请先核对上一笔操作');
 sessionStorage.setItem(key,JSON.stringify(intent));
 try{
  const result=await post(intent.path,intent.body);
  sessionStorage.removeItem(key);return result;
 }catch(err){
  if(!err.uncertain && err.status!==401)sessionStorage.removeItem(key);
  if(err.uncertain && intent.path==='/orders'){
   try{
    const found=await get('/orders/by-request/'+intent.body.requestId);
    sessionStorage.removeItem(key);return found;
   }catch(check){if(check.status===401)throw check}
  }
  throw err;
 }
}
