import { queueExpiryCutoff, replyTimeoutSeconds, mayAcceptLateReplyAfterDisconnect, DEFAULT_GATEWAY_QUARANTINE_WINDOW_MS, gatewayQuarantineExpiry, gatewayQuarantineWindowMs } from "./safety";
import { INTER_USER_COOLDOWN_MS, CANCELLATION_SAFETY_COOLDOWN_MS, laterIsoDeadline, isPriorityGatewayAvailable, type PriorityGatewayStatus, initialWorkerPreferences, isUsefulGatewayResult, nextQualityState, qualityPolicyFromEnv, shouldSuspendGateway, type QualityPolicy, type QualityPolicyEnv } from "./adaptive";
import { createRemoteJWKSet, jwtVerify } from "jose";
interface Env extends QualityPolicyEnv { DB: D1Database; FIREBASE_PROJECT_ID: string; CORS_ORIGIN?: string; GATEWAY_QUARANTINE_WINDOW_MINUTES?: string }
type R = Record<string, any>;
const keys = createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const now = () => new Date().toISOString();
const uid = () => crypto.randomUUID();
const token = () => Array.from(crypto.getRandomValues(new Uint8Array(32))).map(x=>x.toString(16).padStart(2,"0")).join("");
const digest = async (s:string) => Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(s)))).map(x=>x.toString(16).padStart(2,"0")).join("");
class ApiError extends Error { constructor(public status:number, message:string){super(message)} }
const response=(data:any,status=200,origin="*")=>Response.json(data,{status,headers:{"Access-Control-Allow-Origin":origin,"Access-Control-Allow-Headers":"Authorization,Content-Type,Idempotency-Key","Access-Control-Allow-Methods":"GET,POST,PATCH,DELETE,OPTIONS","Cache-Control":"no-store"}});
const first=(db:D1Database,sql:string,...v:any[])=>db.prepare(sql).bind(...v).first<R>();
const all=async(db:D1Database,sql:string,...v:any[])=>(await db.prepare(sql).bind(...v).all<R>()).results||[];
const run=(db:D1Database,sql:string,...v:any[])=>db.prepare(sql).bind(...v).run();
async function extendGlobalDispatchCooldown(db:D1Database,until:string){
 await run(db,"INSERT OR IGNORE INTO dm_gateway_dispatch_state(singleton_id,updated_at) VALUES(1,?)",now());
 await run(db,"UPDATE dm_gateway_dispatch_state SET quiet_until=CASE WHEN quiet_until IS NULL OR quiet_until<? THEN ? ELSE quiet_until END,updated_at=? WHERE singleton_id=1",until,until,now());
}
const validText=(v:any,n:number,min=1)=>typeof v==="string"&&v.trim().length>=min&&v.trim().length<=n;
const onlyKeys=(v:any,keys:string[])=>!!v&&typeof v==="object"&&!Array.isArray(v)&&Object.keys(v).every(k=>keys.includes(k));
const validId=(v:any):v is string=>typeof v==="string"&&/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(v);
async function readBody(req:Request){try{return await req.json() as R}catch{throw new ApiError(400,"Valid JSON body required")}}
function bearer(req:Request){const m=/^Bearer\s+(.+)$/i.exec(req.headers.get("Authorization")||"");if(!m)throw new ApiError(401,"Bearer authentication required");return m[1]}
async function authUser(req:Request,env:Env){
 if(!env.FIREBASE_PROJECT_ID)throw new ApiError(503,"Firebase Authentication is not configured");
 let claims:R;try{claims=(await jwtVerify(bearer(req),keys,{issuer:"https://securetoken.google.com/"+env.FIREBASE_PROJECT_ID,audience:env.FIREBASE_PROJECT_ID,algorithms:["RS256"],requiredClaims:["exp","iat","sub","auth_time"]})).payload as R}catch{throw new ApiError(401,"Invalid Firebase ID token")}
 const t=Math.floor(Date.now()/1000);if(typeof claims.sub!=="string"||!claims.sub||claims.sub.length>128||!Number.isInteger(claims.auth_time)||!Number.isInteger(claims.iat)||claims.auth_time<=0||claims.auth_time>claims.iat+60||claims.auth_time>t+60||claims.iat>t+60)throw new ApiError(401,"Invalid Firebase token claims");
 await run(env.DB,"INSERT INTO dm_users(id,auth_subject) VALUES(?,?) ON CONFLICT(auth_subject) DO NOTHING",uid(),claims.sub);
 const user=await first(env.DB,"SELECT id,auth_subject FROM dm_users WHERE auth_subject=?",claims.sub);if(!user)throw new ApiError(500,"Unable to resolve user");
 const verifiedEmail=typeof claims.email==="string"?claims.email.trim().toLowerCase():"";
 if(claims.email_verified===true&&verifiedEmail==="isaiahoyegun@gmail.com")await run(env.DB,"INSERT INTO dm_controller_operators(user_id,active) VALUES(?,1) ON CONFLICT(user_id) DO UPDATE SET active=1",user.id);
 return user;
}
async function authGateway(req:Request,env:Env){
 const raw=bearer(req);if(!/^[0-9a-f]{64}$/i.test(raw))throw new ApiError(401,"Invalid Gateway credential");
 const g=await first(env.DB,"SELECT * FROM dm_gateways WHERE credential_hash=? AND revoked_at IS NULL",await digest(raw));if(!g)throw new ApiError(401,"Gateway credential invalid or revoked");return g;
}
async function membership(db:D1Database,t:string,u:string){const x=await first(db,"SELECT role FROM dm_tenant_memberships WHERE tenant_id=? AND user_id=?",t,u);if(!x)throw new ApiError(404,"Tenant or resource not found");return x}
async function refreshBatch(db:D1Database,b:string){
 await run(db,"UPDATE dm_check_batches SET completed_jobs=(SELECT count(*) FROM dm_check_jobs WHERE batch_id=? AND state='COMPLETED'),failed_jobs=(SELECT count(*) FROM dm_check_jobs WHERE batch_id=? AND state IN ('FAILED','AMBIGUOUS')),status=CASE WHEN EXISTS(SELECT 1 FROM dm_check_jobs WHERE batch_id=? AND state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) THEN 'RUNNING' WHEN EXISTS(SELECT 1 FROM dm_check_jobs WHERE batch_id=? AND state='FAILED') THEN CASE WHEN EXISTS(SELECT 1 FROM dm_check_jobs WHERE batch_id=? AND state='COMPLETED') THEN 'PARTIAL' ELSE 'FAILED' END WHEN EXISTS(SELECT 1 FROM dm_check_jobs WHERE batch_id=? AND state='CANCELLED') THEN CASE WHEN EXISTS(SELECT 1 FROM dm_check_jobs WHERE batch_id=? AND state='COMPLETED') THEN 'PARTIAL' ELSE 'CANCELLED' END ELSE 'COMPLETED' END,updated_at=? WHERE id=?",b,b,b,b,b,b,b,now(),b);
}
async function advanceRequesterTurn(db:D1Database){
 await run(db,"INSERT OR IGNORE INTO dm_gateway_dispatch_state(singleton_id,updated_at) VALUES(1,?)",now());
 let state=await first(db,"SELECT active_user_id,last_user_id,quiet_until,priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
 const n=now();
 if(state?.priority_user_id){
  const priorityGateway=state.priority_gateway_id?await first(db,"SELECT owner_user_id,revoked_at,health_state,heartbeat_at,sms_permission_ready,inbox_read_ready,telephony_ready,network_ready,worker_service_running,outbound_sms_enabled,selected_sim_ready FROM dm_gateways WHERE id=?",state.priority_gateway_id):null;
  if(!isPriorityGatewayAvailable(priorityGateway as PriorityGatewayStatus | null,state.priority_user_id)){
   await run(db,"UPDATE dm_gateway_dispatch_state SET priority_user_id=NULL,priority_gateway_id=NULL,updated_at=? WHERE singleton_id=1 AND priority_user_id=? AND COALESCE(priority_gateway_id,'')=COALESCE(?,'')",n,state.priority_user_id,state.priority_gateway_id||null);
   state=await first(db,"SELECT active_user_id,last_user_id,quiet_until,priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
  }
 }
 if(state?.priority_user_id){
  const stillPending=await first(db,"SELECT count(*) n FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.requested_by_user_id=? AND j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL",state.priority_user_id);
  if(!(stillPending?.n||0)){
   await run(db,"UPDATE dm_gateway_dispatch_state SET priority_user_id=NULL,priority_gateway_id=NULL,updated_at=? WHERE singleton_id=1",n);
   state={...state,priority_user_id:null,priority_gateway_id:null};
  }
 }
 if(state?.active_user_id){
  if(state.priority_user_id&&state.active_user_id!==state.priority_user_id){
   const inflight=await first(db,"SELECT count(*) n FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.requested_by_user_id=? AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')",state.active_user_id);
   if((inflight?.n||0)>0)return {state:"PREEMPT_DRAIN",active_user_id:state.active_user_id,quiet_until:null,priority_user_id:state.priority_user_id,priority_gateway_id:state.priority_gateway_id};
   const until=laterIsoDeadline(state?.quiet_until,new Date(Date.now()+INTER_USER_COOLDOWN_MS).toISOString());
   await run(db,"UPDATE dm_gateway_dispatch_state SET active_user_id=NULL,last_user_id=?,quiet_until=?,updated_at=? WHERE singleton_id=1 AND active_user_id=?",state.active_user_id,until,n,state.active_user_id);
   state=await first(db,"SELECT active_user_id,last_user_id,quiet_until,priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
  }else{
   const remaining=await first(db,"SELECT count(*) n FROM dm_check_jobs WHERE requested_by_user_id=? AND state IN('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY')",state.active_user_id);
   if((remaining?.n||0)>0)return {state:"ACTIVE",active_user_id:state.active_user_id,quiet_until:null,priority_user_id:state.priority_user_id,priority_gateway_id:state.priority_gateway_id};
   const until=laterIsoDeadline(state?.quiet_until,new Date(Date.now()+INTER_USER_COOLDOWN_MS).toISOString());
   await run(db,"UPDATE dm_gateway_dispatch_state SET active_user_id=NULL,last_user_id=?,quiet_until=?,priority_user_id=CASE WHEN priority_user_id=? THEN NULL ELSE priority_user_id END,priority_gateway_id=CASE WHEN priority_user_id=? THEN NULL ELSE priority_gateway_id END,updated_at=? WHERE singleton_id=1 AND active_user_id=?",state.active_user_id,until,state.active_user_id,state.active_user_id,n,state.active_user_id);
   state=await first(db,"SELECT active_user_id,last_user_id,quiet_until,priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
  }
 }
 if(state?.active_user_id)return {state:"ACTIVE",active_user_id:state.active_user_id,quiet_until:null,priority_user_id:state.priority_user_id,priority_gateway_id:state.priority_gateway_id};
 if(state?.quiet_until&&Date.parse(state.quiet_until)>Date.now())
  return {state:"INTER_USER_COOLDOWN",active_user_id:null,quiet_until:state.quiet_until,priority_user_id:state.priority_user_id,priority_gateway_id:state.priority_gateway_id};
 if(state?.priority_user_id){
  const priorityPending=await first(db,"SELECT count(*) n FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.requested_by_user_id=? AND j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL",state.priority_user_id);
  if((priorityPending?.n||0)>0){
   await run(db,"UPDATE dm_gateway_dispatch_state SET active_user_id=?,turn_started_at=?,quiet_until=NULL,updated_at=? WHERE singleton_id=1 AND active_user_id IS NULL AND (quiet_until IS NULL OR quiet_until<=?)",state.priority_user_id,n,n,n);
   return {state:"ACTIVE",active_user_id:state.priority_user_id,quiet_until:null,priority_user_id:state.priority_user_id,priority_gateway_id:state.priority_gateway_id};
  }
  await run(db,"UPDATE dm_gateway_dispatch_state SET priority_user_id=NULL,priority_gateway_id=NULL,updated_at=? WHERE singleton_id=1",n);
 }
 const candidate=await first(db,"SELECT j.requested_by_user_id FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL AND EXISTS(SELECT 1 FROM dm_gateway_readiness_challenges rc JOIN dm_gateways g ON g.id=rc.gateway_id WHERE rc.batch_id=j.batch_id AND rc.state='READY' AND rc.expires_at>strftime('%Y-%m-%dT%H:%M:%fZ','now') AND g.revoked_at IS NULL AND g.health_state<>'QUARANTINED' AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND NOT EXISTS(SELECT 1 FROM dm_gateway_quality_state q WHERE q.gateway_id=g.id AND q.quality_state='SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until>strftime('%Y-%m-%dT%H:%M:%fZ','now'))) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) AND NOT EXISTS(SELECT 1 FROM dm_batch_gateway_exclusions ex WHERE ex.batch_id=j.batch_id AND ex.gateway_id=g.id)) ORDER BY b.created_at,j.enqueued_at LIMIT 1");
 if(!candidate)return {state:"IDLE",active_user_id:null,quiet_until:null,priority_user_id:null,priority_gateway_id:null};
 await run(db,"UPDATE dm_gateway_dispatch_state SET active_user_id=?,turn_started_at=?,quiet_until=NULL,updated_at=? WHERE singleton_id=1 AND active_user_id IS NULL AND (quiet_until IS NULL OR quiet_until<=?)",candidate.requested_by_user_id,n,n,n);
 state=await first(db,"SELECT active_user_id,last_user_id,quiet_until,priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
 return state?.active_user_id
  ? {state:"ACTIVE",active_user_id:state.active_user_id,quiet_until:null,priority_user_id:state.priority_user_id,priority_gateway_id:state.priority_gateway_id}
  : {state:state?.quiet_until&&Date.parse(state.quiet_until)>Date.now()?"INTER_USER_COOLDOWN":"IDLE",active_user_id:null,quiet_until:state?.quiet_until||null,priority_user_id:state?.priority_user_id||null,priority_gateway_id:state?.priority_gateway_id||null};
}
async function gatewayQualityReady(db:D1Database,gatewayId:string){
 const n=now();
 await run(db,"UPDATE dm_gateway_quality_state SET quality_state='PROBATION',consecutive_valid=0,updated_at=? WHERE gateway_id=? AND quality_state='SUSPENDED' AND suspended_until IS NOT NULL AND suspended_until<=?",n,gatewayId,n);
 const q=await first(db,"SELECT quality_state,suspended_until FROM dm_gateway_quality_state WHERE gateway_id=?",gatewayId);
 return !q||q.quality_state!=="SUSPENDED";
}
async function recordGatewayQuality(db:D1Database,gatewayId:string,tenantId:string,jobId:string,attemptId:string,outcome:"VALID"|"INVALID",reason:string|null,policy:QualityPolicy){
 const n=now(),job=await first(db,"SELECT canonical_device_id,query_profile FROM dm_check_jobs WHERE id=?",jobId);
 if(!job)return {state:"UNKNOWN"};
 await run(db,"INSERT OR IGNORE INTO dm_gateway_quality_events(gateway_id,tenant_id,job_id,canonical_device_id,query_profile,attempt_id,outcome,reason,created_at) VALUES(?,?,?,?,?,?,?,?,?)",gatewayId,tenantId,jobId,job.canonical_device_id,job.query_profile,attemptId,outcome,reason,n);
 const own=await all(db,"SELECT outcome FROM dm_gateway_quality_events WHERE gateway_id=? AND created_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 minutes') ORDER BY created_at DESC,id DESC LIMIT ?",gatewayId,policy.sampleSize);
 const sameDevicePeers=await all(db,"SELECT outcome FROM dm_gateway_quality_events WHERE tenant_id=? AND canonical_device_id=? AND gateway_id<>? AND created_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 minutes') ORDER BY created_at DESC,id DESC LIMIT 20",tenantId,job.canonical_device_id,gatewayId);
 const peer=sameDevicePeers.length>=3?sameDevicePeers:await all(db,"SELECT outcome FROM dm_gateway_quality_events WHERE tenant_id=? AND query_profile=? AND gateway_id<>? AND created_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 minutes') ORDER BY created_at DESC,id DESC LIMIT 20",tenantId,job.query_profile,gatewayId);
 const deviceFailureShared=sameDevicePeers.length>=policy.peerSampleMinimum&&sameDevicePeers.every((x:any)=>x.outcome==="INVALID");
 const current=await first(db,"SELECT quality_state,consecutive_valid,suspended_until FROM dm_gateway_quality_state WHERE gateway_id=?",gatewayId);
 if(!deviceFailureShared&&shouldSuspendGateway(own.map((x:any)=>x.outcome),peer.map((x:any)=>x.outcome),policy)){
  const until=new Date(Date.now()+policy.suspensionMs).toISOString();
  await run(db,"INSERT INTO dm_gateway_quality_state(gateway_id,quality_state,suspended_until,consecutive_valid,updated_at) VALUES(?,'SUSPENDED',?,0,?) ON CONFLICT(gateway_id) DO UPDATE SET quality_state='SUSPENDED',suspended_until=excluded.suspended_until,consecutive_valid=0,updated_at=excluded.updated_at",gatewayId,until,n);
  await run(db,"UPDATE dm_check_batches SET assigned_gateway_id=NULL,assignment_updated_at=?,updated_at=? WHERE assigned_gateway_id=? AND NOT EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=dm_check_batches.id AND j.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))",n,n,gatewayId);
  await run(db,"INSERT INTO dm_gateway_audit_events(gateway_id,event_type,details,created_at) VALUES(?,?,?,?)",gatewayId,"GATEWAY_QUALITY_SUSPENDED",JSON.stringify({own_recent:own.map((x:any)=>x.outcome),peer_recent:peer.map((x:any)=>x.outcome),suspended_until:until}),n);
  return {state:"SUSPENDED",suspended_until:until};
 }
 const oldState=current?.quality_state||"HEALTHY";
 if(oldState==="SUSPENDED"&&current?.suspended_until&&Date.parse(current.suspended_until)>Date.now())return {state:"SUSPENDED",suspended_until:current.suspended_until};
 const next=nextQualityState(oldState,outcome,current?.consecutive_valid||0,policy.recoverySuccesses);
 const until=next.state==="SUSPENDED"?new Date(Date.now()+5*60_000).toISOString():null;
 await run(db,"INSERT INTO dm_gateway_quality_state(gateway_id,quality_state,suspended_until,consecutive_valid,updated_at) VALUES(?,?,?,?,?) ON CONFLICT(gateway_id) DO UPDATE SET quality_state=excluded.quality_state,suspended_until=excluded.suspended_until,consecutive_valid=excluded.consecutive_valid,updated_at=excluded.updated_at",gatewayId,next.state,until,next.consecutiveValid,n);
 if(next.state==="SUSPENDED")await run(db,"INSERT INTO dm_gateway_audit_events(gateway_id,event_type,details,created_at) VALUES(?,?,?,?)",gatewayId,"GATEWAY_QUALITY_SUSPENDED",JSON.stringify({reason:"invalid result during probation",suspended_until:until}),n);
 return {state:next.state,suspended_until:until};
}
async function dispatchSnapshot(db:D1Database){
 await run(db,"INSERT OR IGNORE INTO dm_gateway_dispatch_state(singleton_id,updated_at) VALUES(1,?)",now());
 const state=await first(db,"SELECT active_user_id,last_user_id,quiet_until,priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
 const remaining=state?.quiet_until?Math.max(0,Math.ceil((Date.parse(state.quiet_until)-Date.now())/1000)):0;
 return {state:state?.priority_user_id&&state?.active_user_id!==state?.priority_user_id?"PREEMPT_DRAIN":state?.active_user_id?"ACTIVE":remaining>0?"INTER_USER_COOLDOWN":state?.priority_user_id?"OWNER_PRIORITY":"IDLE",active_requester_id:state?.active_user_id||null,priority_requester_id:state?.priority_user_id||null,priority_gateway_id:state?.priority_gateway_id||null,quiet_until:state?.quiet_until||null,retry_after_seconds:remaining};
}

async function rebalance(db:D1Database){
 await run(db,"UPDATE dm_check_batches SET assigned_gateway_id=NULL,assignment_updated_at=?,updated_at=? WHERE assigned_gateway_id IS NOT NULL AND EXISTS(SELECT 1 FROM dm_check_jobs q WHERE q.batch_id=dm_check_batches.id AND q.state IN ('QUEUED','RETRY_PENDING')) AND NOT EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=dm_check_batches.id AND j.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) AND NOT EXISTS(SELECT 1 FROM dm_gateways g WHERE g.id=dm_check_batches.assigned_gateway_id AND g.revoked_at IS NULL AND g.health_state<>'QUARANTINED' AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND NOT EXISTS(SELECT 1 FROM dm_gateway_quality_state q WHERE q.gateway_id=g.id AND q.quality_state='SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until>strftime('%Y-%m-%dT%H:%M:%fZ','now'))) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')))",now(),now());
 const batches=await all(db,"SELECT b.id,b.tenant_id,b.requested_by_user_id,(SELECT preferred_gateway_id FROM dm_check_jobs j WHERE j.batch_id=b.id AND preferred_gateway_id IS NOT NULL LIMIT 1) pref FROM dm_check_batches b WHERE b.assigned_gateway_id IS NULL AND b.cancellation_requested_at IS NULL AND EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=b.id AND j.state IN ('QUEUED','RETRY_PENDING')) ORDER BY COALESCE((SELECT last_served_at FROM dm_tenant_dispatch_state s WHERE s.tenant_id=b.tenant_id),''),b.created_at LIMIT 10");
 for(const b of batches){
  let g=b.pref?await first(db,"SELECT id FROM dm_gateways WHERE id=? AND owner_user_id=? AND revoked_at IS NULL AND health_state<>'QUARANTINED' AND heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND NOT EXISTS(SELECT 1 FROM dm_gateway_quality_state q WHERE q.gateway_id=dm_gateways.id AND q.quality_state='SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until>strftime('%Y-%m-%dT%H:%M:%fZ','now'))) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=dm_gateways.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))",b.pref,b.requested_by_user_id):null;
  if(!g)g=await first(db,"SELECT id FROM dm_gateways WHERE revoked_at IS NULL AND health_state<>'QUARANTINED' AND heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND (owner_user_id=? OR accept_pool_jobs=1) AND NOT EXISTS(SELECT 1 FROM dm_gateway_quality_state q WHERE q.gateway_id=dm_gateways.id AND q.quality_state='SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until>strftime('%Y-%m-%dT%H:%M:%fZ','now'))) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=dm_gateways.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) ORDER BY (SELECT count(*) FROM dm_check_batches WHERE assigned_gateway_id=dm_gateways.id AND status IN ('QUEUED','RUNNING')),created_at LIMIT 1",b.requested_by_user_id);
  if(g){const assigned=await run(db,"UPDATE dm_check_batches SET assigned_gateway_id=?,assignment_updated_at=?,updated_at=? WHERE id=? AND assigned_gateway_id IS NULL",g.id,now(),now(),b.id);if(assigned.meta.changes)await run(db,"INSERT INTO dm_tenant_dispatch_state(tenant_id,last_served_at,updated_at) VALUES(?,?,?) ON CONFLICT(tenant_id) DO UPDATE SET last_served_at=excluded.last_served_at,updated_at=excluded.updated_at",b.tenant_id,now(),now());}
 }
}
async function resolveExpiredReplyWindows(db:D1Database){
 const n=now(),expired=await all(db,"SELECT a.id,a.job_id,a.gateway_id,a.state attempt_state,j.batch_id,g.health_state gateway_health FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id JOIN dm_gateways g ON g.id=a.gateway_id WHERE (a.state='AWAITING_REPLY' AND a.reply_deadline_at<=?) OR (a.state='SENDING' AND a.lease_expires_at<=?) LIMIT 20",n,n);
 for(const a of expired){
  await db.batch([
   db.prepare("UPDATE dm_job_attempts SET state='AMBIGUOUS',failure_code=CASE WHEN state='SENDING' THEN 'SEND_STATE_UNCERTAIN' ELSE 'REPLY_WINDOW_EXPIRED' END,completed_at=? WHERE id=? AND ((state='AWAITING_REPLY' AND reply_deadline_at<=?) OR (state='SENDING' AND lease_expires_at<=?))").bind(n,a.id,n,n),
   db.prepare("UPDATE dm_check_jobs SET state=CASE WHEN EXISTS(SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome IN('CANCELLED_AFTER_SEND','BLOCKED_QUARANTINED')) OR EXISTS(SELECT 1 FROM dm_check_batches WHERE id=? AND cancellation_requested_at IS NOT NULL) THEN 'CANCELLED' ELSE 'AMBIGUOUS' END,updated_at=? WHERE id=? AND state IN('SENDING','AWAITING_REPLY') AND active_attempt_id=?").bind(a.id,a.batch_id,n,a.job_id,a.id),
   db.prepare("UPDATE dm_gateways SET health_state='QUARANTINED',quarantined_reason='SMS send/reply outcome is uncertain; inbox correlation requires review',accept_pool_jobs=0,updated_at=? WHERE id=? AND health_state<>'QUARANTINED'").bind(n,a.gateway_id)
  ]);
  if(a.gateway_health!=="QUARANTINED")await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at) VALUES(?,?,?,?)",a.gateway_id,a.gateway_health,"QUARANTINED",n);
  await refreshBatch(db,a.batch_id);
 }
 return expired.length;
}
async function claim(db:D1Database,gid:string,onStage:(stage:string)=>void=()=>{}){
 onStage("expire_reply_windows");
 await resolveExpiredReplyWindows(db);
 onStage("gateway_readiness");
 const g=await first(db,"SELECT * FROM dm_gateways WHERE id=? AND revoked_at IS NULL",gid);
 if(!g||g.health_state==="QUARANTINED"||!g.heartbeat_at||Date.now()-Date.parse(g.heartbeat_at)>60000)return null;
 onStage("quality_readiness");
 if(!await gatewayQualityReady(db,gid))return null;
 onStage("dispatch_state_initialize");
 // A claimed Gateway signals owner priority as soon as the owner has queued work.
 await run(db,"INSERT OR IGNORE INTO dm_gateway_dispatch_state(singleton_id,updated_at) VALUES(1,?)",now());
 onStage("owner_priority_reconcile");
 const existingPriority=await first(db,"SELECT priority_user_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
 if(existingPriority?.priority_user_id){
  const stillQueued=await first(db,"SELECT 1 ok FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.requested_by_user_id=? AND j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL LIMIT 1",existingPriority.priority_user_id);
  if(!stillQueued)await run(db,"UPDATE dm_gateway_dispatch_state SET priority_user_id=NULL,priority_gateway_id=NULL,updated_at=? WHERE singleton_id=1 AND priority_user_id=?",now(),existingPriority.priority_user_id);
 }
 onStage("owner_pending_check");
 const ownerPending=await first(db,"SELECT 1 ok FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.requested_by_user_id=? AND j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL LIMIT 1",g.owner_user_id);
 if(ownerPending){
  // First owner request wins; simultaneous claimed Gateways cannot overwrite one another's turn.
  await run(db,"UPDATE dm_gateway_dispatch_state SET priority_user_id=?,priority_gateway_id=?,updated_at=? WHERE singleton_id=1 AND (priority_user_id IS NULL OR priority_user_id=?)",g.owner_user_id,gid,now(),g.owner_user_id);
 }
 // Do not dispatch more community work once owner priority is raised. An unsent lease is safe to return;
 // a sent/uncertain SMS is never cancelled and must settle before the owner turn can begin.
 onStage("active_attempt_check");
 const priorityState=await first(db,"SELECT priority_user_id,priority_gateway_id FROM dm_gateway_dispatch_state WHERE singleton_id=1");
 const activeAttempt=await first(db,"SELECT a.id,a.job_id,a.state,a.send_started_at,a.sms_sent_at,j.batch_id,j.requested_by_user_id FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE a.gateway_id=? AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') LIMIT 1",gid);
 if(activeAttempt){
  if(priorityState?.priority_user_id&&activeAttempt.requested_by_user_id!==priorityState.priority_user_id&&activeAttempt.state==="LEASED"&&!activeAttempt.send_started_at&&!activeAttempt.sms_sent_at){
   const n=now();
   await db.batch([
    db.prepare("UPDATE dm_job_attempts SET state='REJECTED',completed_at=?,failure_code='OWNER_PRIORITY_YIELD_BEFORE_SEND' WHERE id=? AND state='LEASED' AND send_started_at IS NULL AND sms_sent_at IS NULL").bind(n,activeAttempt.id),
    db.prepare("UPDATE dm_check_jobs SET state='RETRY_PENDING',active_attempt_id=NULL,updated_at=? WHERE id=? AND active_attempt_id=? AND state='LEASED'").bind(n,activeAttempt.job_id,activeAttempt.id)
   ]);
   await refreshBatch(db,activeAttempt.batch_id);
  }else return null;
 }
 onStage("requester_turn_advance");
 const turn=await advanceRequesterTurn(db);
 if(turn.state!=="ACTIVE"||!turn.active_user_id)return null;
 if(turn.priority_user_id&&turn.active_user_id===turn.priority_user_id&&turn.priority_gateway_id!==gid){
  const ownerReadiness=await first(db,"SELECT rc.state FROM dm_gateway_readiness_challenges rc JOIN dm_check_jobs j ON j.batch_id=rc.batch_id JOIN dm_check_batches b ON b.id=j.batch_id JOIN dm_gateways pg ON pg.id=rc.gateway_id WHERE rc.gateway_id=? AND j.requested_by_user_id=? AND j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL AND rc.state IN('PENDING','READY') AND rc.expires_at>? AND pg.revoked_at IS NULL AND pg.health_state<>'QUARANTINED' AND pg.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND NOT EXISTS(SELECT 1 FROM dm_job_attempts pa WHERE pa.gateway_id=pg.id AND pa.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) ORDER BY rc.issued_at DESC LIMIT 1",turn.priority_gateway_id,turn.priority_user_id,now());
  if(ownerReadiness)return null;
 }
 const activeUser=turn.active_user_id;
 if(turn.priority_user_id===g.owner_user_id&&turn.priority_gateway_id===gid){
  onStage("owner_priority_yield");
  // Return every unfinished community batch assigned to this Gateway; original creation/enqueue
  // timestamps are retained so the community queue can resume in its prior FIFO position.
  await run(db,"UPDATE dm_check_batches SET assigned_gateway_id=NULL,assignment_updated_at=?,updated_at=? WHERE assigned_gateway_id=? AND requested_by_user_id<>? AND cancellation_requested_at IS NULL AND EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=dm_check_batches.id AND j.state IN('QUEUED','RETRY_PENDING')) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=dm_check_batches.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))",now(),now(),gid,g.owner_user_id);
 }
 onStage("job_selection");
 const job=await first(db,"SELECT j.id FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id JOIN dm_gateways g ON g.id=? WHERE b.cancellation_requested_at IS NULL AND j.state IN ('QUEUED','RETRY_PENDING') AND EXISTS(SELECT 1 FROM dm_gateway_readiness_challenges rc WHERE rc.batch_id=b.id AND rc.gateway_id=g.id AND rc.state='READY' AND rc.expires_at>strftime('%Y-%m-%dT%H:%M:%fZ','now')) AND (j.last_failed_gateway_id IS NULL OR j.last_failed_gateway_id<>?) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts failed WHERE failed.job_id=j.id AND failed.gateway_id=? AND failed.failure_code='UNUSABLE_RESULT') AND NOT EXISTS(SELECT 1 FROM dm_batch_gateway_exclusions ex WHERE ex.batch_id=j.batch_id AND ex.gateway_id=?) AND 1=1 AND (j.preferred_gateway_id IS NULL OR j.preferred_gateway_id=? OR g.owner_user_id=b.requested_by_user_id OR NOT EXISTS(SELECT 1 FROM dm_gateways pg WHERE pg.id=j.preferred_gateway_id AND pg.revoked_at IS NULL AND pg.health_state<>'QUARANTINED' AND pg.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND EXISTS(SELECT 1 FROM dm_gateway_readiness_challenges pc WHERE pc.batch_id=b.id AND pc.gateway_id=pg.id AND pc.state IN('PENDING','READY') AND pc.expires_at>strftime('%Y-%m-%dT%H:%M:%fZ','now')) AND NOT EXISTS(SELECT 1 FROM dm_gateway_quality_state pq WHERE pq.gateway_id=pg.id AND pq.quality_state='SUSPENDED' AND (pq.suspended_until IS NULL OR pq.suspended_until>strftime('%Y-%m-%dT%H:%M:%fZ','now'))) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts pa WHERE pa.gateway_id=pg.id AND pa.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) AND COALESCE((SELECT AVG((julianday(ca.reply_received_at)-julianday(ca.sms_sent_at))*86400.0) FROM (SELECT reply_received_at,sms_sent_at FROM dm_job_attempts WHERE gateway_id=g.id AND state='COMPLETED' AND reply_received_at IS NOT NULL AND sms_sent_at IS NOT NULL ORDER BY reply_received_at DESC LIMIT 10) ca),999999)>=COALESCE((SELECT AVG((julianday(pa.reply_received_at)-julianday(pa.sms_sent_at))*86400.0) FROM (SELECT reply_received_at,sms_sent_at FROM dm_job_attempts WHERE gateway_id=pg.id AND state='COMPLETED' AND reply_received_at IS NOT NULL AND sms_sent_at IS NOT NULL ORDER BY reply_received_at DESC LIMIT 10) pa),999999))) AND EXISTS(SELECT 1 FROM dm_tenant_device_access da WHERE da.tenant_id=j.tenant_id AND da.canonical_device_id=j.canonical_device_id AND da.access_state='ACTIVE') ORDER BY CASE WHEN j.requested_by_user_id=g.owner_user_id THEN 0 ELSE 1 END,CASE WHEN j.preferred_gateway_id=? THEN 0 ELSE 1 END,COALESCE((SELECT last_served_at FROM dm_requester_dispatch_state d WHERE d.tenant_id=j.tenant_id AND d.requested_by_user_id=j.requested_by_user_id),''),b.created_at,j.enqueued_at LIMIT 1",gid,gid,gid,gid,gid,gid);if(!job)return null;
 onStage("lease_create");
 const aid=uid(),secret=token(),secretHash=await digest(secret),n=now(),expiry=new Date(Date.now()+120000).toISOString();
 await db.batch([
  db.prepare("UPDATE dm_check_jobs SET state='LEASED',attempt_count=attempt_count+1,active_attempt_id=?,updated_at=? WHERE id=? AND state IN ('QUEUED','RETRY_PENDING') AND (last_failed_gateway_id IS NULL OR last_failed_gateway_id<>?) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts failed WHERE failed.job_id=dm_check_jobs.id AND failed.gateway_id=? AND failed.failure_code='UNUSABLE_RESULT') AND NOT EXISTS(SELECT 1 FROM dm_job_attempts WHERE gateway_id=? AND state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) AND EXISTS(SELECT 1 FROM dm_gateways g WHERE g.id=? AND g.health_state<>'QUARANTINED' AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds')) AND EXISTS(SELECT 1 FROM dm_gateway_readiness_challenges rc WHERE rc.batch_id=dm_check_jobs.batch_id AND rc.gateway_id=? AND rc.state='READY' AND rc.expires_at>?) AND NOT EXISTS(SELECT 1 FROM dm_batch_gateway_exclusions ex WHERE ex.batch_id=dm_check_jobs.batch_id AND ex.gateway_id=?) AND EXISTS(SELECT 1 FROM dm_tenant_device_access da WHERE da.tenant_id=dm_check_jobs.tenant_id AND da.canonical_device_id=dm_check_jobs.canonical_device_id AND da.access_state='ACTIVE')").bind(aid,n,job.id,gid,gid,gid,gid,gid,gid,now()),
  db.prepare("INSERT INTO dm_job_attempts(id,job_id,gateway_id,attempt_number,lease_token_hash,state,leased_at,lease_expires_at,created_at) SELECT ?,id,?,attempt_count,?,'LEASED',?,?,? FROM dm_check_jobs WHERE id=? AND active_attempt_id=? AND state='LEASED'").bind(aid,gid,secretHash,n,expiry,n,job.id,aid)
 ]);
 onStage("lease_verify");
 const a=await first(db,"SELECT a.id attempt_id,a.job_id,a.attempt_number,a.lease_expires_at,j.canonical_device_id,j.query_profile FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE a.id=? AND a.lease_token_hash=? AND a.state='LEASED'",aid,secretHash);if(!a)return null;
 onStage("batch_mark_running");
 await run(db,"UPDATE dm_check_batches SET status='RUNNING',processing_started_at=COALESCE(processing_started_at,?),updated_at=? WHERE id=(SELECT batch_id FROM dm_check_jobs WHERE id=?)",n,n,a.job_id);
 onStage("requester_fairness_update");
 const owner=await first(db,"SELECT tenant_id,requested_by_user_id FROM dm_check_jobs WHERE id=?",a.job_id);
 if(owner)await run(db,"INSERT INTO dm_requester_dispatch_state(tenant_id,requested_by_user_id,last_served_at,updated_at) VALUES(?,?,?,?) ON CONFLICT(tenant_id,requested_by_user_id) DO UPDATE SET last_served_at=excluded.last_served_at,updated_at=excluded.updated_at",owner.tenant_id,owner.requested_by_user_id,n,n);
 return {...a,lease_token:secret};
}
async function pruneExpiredHistory(db:D1Database){
 await run(db,"DELETE FROM dm_daily_sms_results WHERE business_date<date('now','-62 days')");
 await run(db,"DELETE FROM dm_tenant_queue_snapshots WHERE captured_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 days')");
 await run(db,"DELETE FROM dm_gateway_readiness_challenges WHERE expires_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-1 day')");
}
async function expireUnclaimedQueueJobs(db:D1Database,n:string){
 const cutoff=queueExpiryCutoff(Date.parse(n));
 const staleBatches=await all(db,"SELECT b.id,b.tenant_id FROM dm_check_batches b WHERE b.cancellation_requested_at IS NULL AND EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=b.id AND j.state IN('QUEUED','RETRY_PENDING') AND j.enqueued_at<=? AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.job_id=j.id AND (a.sms_sent_at IS NOT NULL OR a.state IN('SENDING','AWAITING_REPLY','AMBIGUOUS')))) ORDER BY b.created_at LIMIT 20",cutoff);
 let expiredJobs=0;
 for(const batch of staleBatches){
  const result=await run(db,"UPDATE dm_check_jobs SET state='FAILED',updated_at=? WHERE batch_id=? AND state IN('QUEUED','RETRY_PENDING') AND enqueued_at<=? AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.job_id=dm_check_jobs.id AND (a.sms_sent_at IS NOT NULL OR a.state IN('SENDING','AWAITING_REPLY','AMBIGUOUS')))",n,batch.id,cutoff);
  const count=result.meta.changes||0;
  if(count>0){
   expiredJobs+=count;
   await run(db,"INSERT INTO dm_gateway_audit_events(tenant_id,event_type,details,created_at) VALUES(?,?,?,?)",batch.tenant_id,"QUEUE_BATCH_EXPIRED",JSON.stringify({batch_id:batch.id,expired_jobs:count,queue_age_limit_hours:6,reason:"UNCLAIMED_QUEUE_TTL"}),n);
   await refreshBatch(db,batch.id);
  }
 }
 return expiredJobs;
}
async function expireAmbiguousQuarantines(db:D1Database,n:string){
 const due=await all(db,"SELECT j.id job_id,j.batch_id,j.tenant_id,j.requested_by_user_id,j.quarantine_started_at,j.quarantine_expires_at,j.failure_code job_failure_code,a.id attempt_id,a.gateway_id,a.failure_code attempt_failure_code FROM dm_check_jobs j JOIN dm_job_attempts a ON a.id=j.active_attempt_id WHERE j.state='AMBIGUOUS' AND a.state='AMBIGUOUS' AND j.quarantine_expires_at IS NOT NULL AND j.quarantine_expires_at<=? LIMIT 20",n);
 let expired=0;
 for(const item of due){
  const changed=await run(db,"UPDATE dm_check_jobs SET state='FAILED',active_attempt_id=NULL,failure_code='EXPIRED_UNRESOLVED',updated_at=? WHERE id=? AND state='AMBIGUOUS' AND active_attempt_id=? AND quarantine_expires_at<=?",n,item.job_id,item.attempt_id,n);
  if(!(changed.meta.changes||0))continue;
  await db.batch([
   db.prepare("UPDATE dm_job_attempts SET failure_code='EXPIRED_UNRESOLVED',completed_at=COALESCE(completed_at,?) WHERE id=? AND state='AMBIGUOUS'").bind(n,item.attempt_id),
   db.prepare("INSERT INTO dm_gateway_audit_events(tenant_id,gateway_id,job_id,event_type,details,created_at) VALUES(?,?,?,?,?,?)").bind(item.tenant_id,item.gateway_id,item.job_id,"GATEWAY_QUARANTINE_EXPIRED_UNRESOLVED",JSON.stringify({attempt_id:item.attempt_id,quarantine_reason:item.attempt_failure_code||item.job_failure_code||"UNSPECIFIED",quarantine_started_at:item.quarantine_started_at,quarantine_expires_at:item.quarantine_expires_at,quarantine_age_ms:Math.max(0,Date.parse(n)-Date.parse(item.quarantine_started_at||n)),outcome:"EXPIRED_UNRESOLVED",ambiguous_sms_resent:false}),n),
   db.prepare("INSERT INTO dm_user_notifications(user_id,batch_id,title,message,action_required,created_at) VALUES(?,?,?,?,0,?)").bind(item.requested_by_user_id,item.batch_id,"Gateway result could not be confirmed","This SMS may have been sent, but its result could not be confirmed within the configured safety window. The request is closed as unresolved. DevMonitor will not automatically resend the SMS.",n)
  ]);
  expired++;
  await refreshBatch(db,item.batch_id);
 }
 if(expired>0){await advanceRequesterTurn(db);await rebalance(db);}
 return expired;
}
async function recover(db:D1Database,runMaintenance=false,quarantineWindowMs=DEFAULT_GATEWAY_QUARANTINE_WINDOW_MS){
 const n=now();
 let revoked:R[]=[];
 let stale:R[]=[];
 if(runMaintenance){
  revoked=await all(db,"SELECT id,batch_id FROM dm_check_jobs WHERE state IN ('QUEUED','RETRY_PENDING') AND NOT EXISTS(SELECT 1 FROM dm_tenant_device_access da WHERE da.tenant_id=dm_check_jobs.tenant_id AND da.canonical_device_id=dm_check_jobs.canonical_device_id AND da.access_state='ACTIVE') LIMIT 10");
  for(const j of revoked){await run(db,"UPDATE dm_check_jobs SET state='FAILED',active_attempt_id=NULL,updated_at=? WHERE id=? AND state IN ('QUEUED','RETRY_PENDING')",n,j.id);await refreshBatch(db,j.batch_id)}
  stale=await all(db,"SELECT id,health_state FROM dm_gateways WHERE health_state='READY' AND revoked_at IS NULL AND heartbeat_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') LIMIT 20");
  for(const g of stale){await run(db,"UPDATE dm_gateways SET health_state='OFFLINE',updated_at=? WHERE id=? AND health_state='READY'",n,g.id);await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at) VALUES(?,?,?,?)",g.id,g.health_state,"OFFLINE",n)}
 }
 const expired=await all(db,"SELECT a.id,a.job_id,a.gateway_id,a.state,a.send_started_at,a.sms_sent_at,j.batch_id,j.attempt_count,j.max_attempts,g.health_state gateway_health FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id JOIN dm_gateways g ON g.id=a.gateway_id WHERE (a.state='LEASED' AND a.lease_expires_at<?) OR (a.state='SENDING' AND a.lease_expires_at<?) OR (a.state='AWAITING_REPLY' AND a.reply_deadline_at<?) LIMIT 8",n,n,n);
 for(const a of expired){
  if(a.state==="LEASED"&&!a.send_started_at&&!a.sms_sent_at)await db.batch([db.prepare("UPDATE dm_job_attempts SET state='TIMED_OUT',completed_at=?,failure_code='LEASE_EXPIRED_BEFORE_SEND' WHERE id=? AND state='LEASED'").bind(n,a.id),db.prepare("UPDATE dm_check_jobs SET state=CASE WHEN attempt_count<max_attempts THEN 'RETRY_PENDING' ELSE 'FAILED' END,active_attempt_id=NULL,updated_at=? WHERE id=? AND state='LEASED'").bind(n,a.job_id)]);
  else {const quarantineExpiresAt=gatewayQuarantineExpiry(n,quarantineWindowMs);await db.batch([db.prepare("UPDATE dm_job_attempts SET state='AMBIGUOUS',failure_code='POSSIBLE_SEND_OR_REPLY_TIMEOUT',quarantine_started_at=COALESCE(quarantine_started_at,?),quarantine_expires_at=COALESCE(quarantine_expires_at,?) WHERE id=? AND state IN ('SENDING','AWAITING_REPLY')").bind(n,quarantineExpiresAt,a.id),db.prepare("UPDATE dm_check_jobs SET state=CASE WHEN EXISTS(SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome IN('CANCELLED_AFTER_SEND','BLOCKED_QUARANTINED')) OR EXISTS(SELECT 1 FROM dm_check_batches WHERE id=? AND cancellation_requested_at IS NOT NULL) THEN 'CANCELLED' ELSE 'AMBIGUOUS' END,failure_code='POSSIBLE_SEND_OR_REPLY_TIMEOUT',quarantine_started_at=COALESCE(quarantine_started_at,?),quarantine_expires_at=COALESCE(quarantine_expires_at,?),updated_at=? WHERE id=? AND state IN ('SENDING','AWAITING_REPLY')").bind(a.id,a.batch_id,n,quarantineExpiresAt,n,a.job_id),db.prepare("UPDATE dm_gateways SET health_state='QUARANTINED',quarantined_reason='Possible SMS transmission; operator review required',accept_pool_jobs=0,updated_at=? WHERE id=?").bind(n,a.gateway_id)]);}if(a.gateway_health!=="QUARANTINED")await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at) VALUES(?,?,?,?)",a.gateway_id,a.gateway_health,"QUARANTINED",n);
  await refreshBatch(db,a.batch_id);
 }
 const expiredQuarantines=await expireAmbiguousQuarantines(db,n);
 const expiredQueuedJobs=runMaintenance?await expireUnclaimedQueueJobs(db,n):0;
  if(expired.length>0||runMaintenance||expiredQueuedJobs>0)await advanceRequesterTurn(db);
 if(runMaintenance){
  await rebalance(db);
  const minute=new Date(Math.floor(Date.parse(n)/300000)*300000).toISOString().slice(0,16)+":00.000Z";
  await run(db,"INSERT INTO dm_tenant_queue_snapshots(tenant_id,captured_at,snapshot_minute,pending_devices,waiting_devices,active_devices,waiting_requests,active_requests,ready_gateways,busy_gateways) SELECT t.id,?,?,(SELECT count(*) FROM dm_check_jobs j WHERE j.tenant_id=t.id AND j.state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')),(SELECT count(*) FROM dm_check_jobs j WHERE j.tenant_id=t.id AND j.state IN ('QUEUED','RETRY_PENDING')),(SELECT count(*) FROM dm_check_jobs j WHERE j.tenant_id=t.id AND j.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')),(SELECT count(DISTINCT b.id) FROM dm_check_batches b JOIN dm_check_jobs j ON j.batch_id=b.id WHERE b.tenant_id=t.id AND j.state IN ('QUEUED','RETRY_PENDING')),(SELECT count(DISTINCT b.id) FROM dm_check_batches b JOIN dm_check_jobs j ON j.batch_id=b.id WHERE b.tenant_id=t.id AND j.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')),(SELECT count(*) FROM dm_gateways g WHERE g.health_state='READY' AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds')),(SELECT count(*) FROM dm_gateways g WHERE g.health_state='READY' AND EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))) FROM dm_tenants t WHERE 1 ON CONFLICT(tenant_id,snapshot_minute) DO NOTHING",n,minute);
 }
 return {revoked_jobs:revoked.length,stale_gateways:stale.length,expired_attempts:expired.length,expired_quarantines:expiredQuarantines,expired_queued_jobs:expiredQueuedJobs,maintenance:runMaintenance};
}
async function handle(req:Request,env:Env):Promise<Response>{
 const origin=env.CORS_ORIGIN||"*",db=env.DB;if(req.method==="OPTIONS")return new Response(null,{status:204,headers:{"Access-Control-Allow-Origin":origin,"Access-Control-Allow-Headers":"Authorization,Content-Type,Idempotency-Key","Access-Control-Allow-Methods":"GET,POST,PATCH,DELETE,OPTIONS"}});
 const u=new URL(req.url),p=u.pathname,m=req.method;
 try{
  if(m==="GET"&&p==="/health"){
   const x=await first(db,"SELECT 1 ok");
   const requiredTables=["dm_gateway_dispatch_state","dm_gateway_quality_state","dm_gateway_quality_events","dm_gateway_enrollment_limits","dm_gateway_pairing_codes","dm_gateway_readiness_challenges"];
   const present=await all(db,"SELECT name FROM sqlite_master WHERE type='table' AND name IN (?,?,?,?,?,?)",...requiredTables);
   const names=new Set(present.map((row:any)=>row.name));
   const missing=requiredTables.filter(name=>!names.has(name));
   const dispatch=await first(db,"SELECT sql FROM sqlite_master WHERE type='table' AND name='dm_gateway_dispatch_state'");
   if(!String(dispatch?.sql||"").includes("priority_gateway_id"))missing.push("dm_gateway_dispatch_state.priority_gateway_id");
   const ready=x?.ok===1&&missing.length===0;
   return response({status:ready?"ok":"degraded",database_configured:x?.ok===1,schema_ready:missing.length===0,missing_schema:missing},ready?200:503,origin);
  }
  if(m==="GET"&&p==="/v1/operator/status"){
   const me=await authUser(req,env),operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);
   return response({is_operator:!!operator&&operator.active===1},200,origin);
  }
  if(m==="GET"&&p==="/v1/operator/overview"){
   const me=await authUser(req,env),operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);
   if(!operator||operator.active!==1)throw new ApiError(403,"Controller operator role required");
   const batches=await all(db,"SELECT b.id,b.tenant_id,b.status,b.total_jobs,b.completed_jobs,b.failed_jobs,b.created_at,b.updated_at,SUM(CASE WHEN j.state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') THEN 1 ELSE 0 END) pending_jobs,SUM(CASE WHEN j.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') THEN 1 ELSE 0 END) active_jobs,SUM(CASE WHEN j.state='CANCELLED' THEN 1 ELSE 0 END) cancelled_jobs FROM dm_check_batches b LEFT JOIN dm_check_jobs j ON j.batch_id=b.id GROUP BY b.id ORDER BY b.created_at DESC LIMIT 30");
   const gateways=await all(db,"SELECT id,display_name,health_state,accept_pool_jobs,app_version,sms_permission_ready,inbox_read_ready,telephony_ready,network_ready,heartbeat_at,quarantined_reason,cancellation_cooldown_until FROM dm_gateways WHERE revoked_at IS NULL ORDER BY updated_at DESC LIMIT 30");
   const attempts=await all(db,"SELECT a.id attempt_id,a.state attempt_state,a.failure_code,a.created_at,a.gateway_id,g.display_name,j.id job_id,j.canonical_device_id,j.state job_state,j.batch_id FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id LEFT JOIN dm_gateways g ON g.id=a.gateway_id WHERE a.state='AMBIGUOUS' ORDER BY a.created_at DESC LIMIT 30");
   return response({is_operator:true,batches,gateways,ambiguous_attempts:attempts},200,origin);
  }
  if(m==="GET"&&p==="/v1/client/notifications"){
   const me=await authUser(req,env);const notifications=await all(db,"SELECT id,title,message,action_required,created_at,read_at FROM dm_user_notifications WHERE user_id=? ORDER BY created_at DESC LIMIT 50",me.id);return response({notifications},200,origin);
  }
  if(m==="POST"&&p==="/v1/client/notifications/read"){
   const me=await authUser(req,env),b=await readBody(req);if(!onlyKeys(b,["notification_id"])||!Number.isInteger(b.notification_id))throw new ApiError(400,"notification_id required");await run(db,"UPDATE dm_user_notifications SET read_at=? WHERE id=? AND user_id=? AND read_at IS NULL",now(),b.notification_id,me.id);return response({read:true},200,origin);
  }
  if(m==="GET"&&p==="/v1/operator/overview"){
   const me=await authUser(req,env),operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);if(!operator||operator.active!==1)throw new ApiError(403,"Controller operator role required");
   const batches=await all(db,"SELECT b.id,b.tenant_id,b.requested_by_user_id,b.status,b.total_jobs,b.completed_jobs,b.failed_jobs,b.created_at,b.updated_at,b.cancellation_requested_at,b.cancellation_reason,SUM(CASE WHEN j.state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') THEN 1 ELSE 0 END) pending_jobs,SUM(CASE WHEN j.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') THEN 1 ELSE 0 END) active_jobs,SUM(CASE WHEN j.state='CANCELLED' THEN 1 ELSE 0 END) cancelled_jobs FROM dm_check_batches b LEFT JOIN dm_check_jobs j ON j.batch_id=b.id GROUP BY b.id ORDER BY b.created_at DESC LIMIT 30");
   const gateways=await all(db,"SELECT id,display_name,health_state,accept_pool_jobs,app_version,sms_permission_ready,inbox_read_ready,telephony_ready,network_ready,heartbeat_at,quarantined_reason,cancellation_cooldown_until,CASE WHEN heartbeat_at IS NULL OR heartbeat_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-24 hours') OR health_state='OFFLINE' THEN 1 ELSE 0 END stale_candidate,CASE WHEN EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=dm_gateways.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) THEN 1 ELSE 0 END has_active_attempt FROM dm_gateways WHERE revoked_at IS NULL ORDER BY updated_at DESC LIMIT 100");
   const attempts=await all(db,"SELECT a.id attempt_id,a.state attempt_state,a.failure_code,a.created_at,a.gateway_id,g.display_name,j.id job_id,j.canonical_device_id,j.state job_state,j.batch_id FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id LEFT JOIN dm_gateways g ON g.id=a.gateway_id WHERE a.state='AMBIGUOUS' ORDER BY a.created_at DESC LIMIT 30");
   const counts=await first(db,"SELECT (SELECT count(*) FROM dm_tenants) tenants,(SELECT count(*) FROM dm_gateways WHERE revoked_at IS NULL) gateways,(SELECT count(*) FROM dm_check_batches) batches,(SELECT count(*) FROM dm_check_jobs WHERE state IN('QUEUED','RETRY_PENDING')) queued_jobs,(SELECT count(*) FROM dm_check_jobs WHERE state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) active_or_uncertain_jobs");return response({is_operator:true,batches,gateways,ambiguous_attempts:attempts,system_counts:counts},200,origin);
  }
  if(m==="POST"&&p==="/v1/operator/queue/reset"){
   const me=await authUser(req,env),operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);if(!operator||operator.active!==1)throw new ApiError(403,"Controller operator role required");const b=await readBody(req);if(!onlyKeys(b,["confirmation"])||b.confirmation!=="CLEAR ALL QUEUE")throw new ApiError(400,"Type CLEAR ALL QUEUE to confirm this operation");
   const batches=await all(db,"SELECT b.id,b.tenant_id,b.requested_by_user_id FROM dm_check_batches b WHERE EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=b.id AND j.state IN('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))");let cancelled=0,protectedCount=0,notified=0;const n=now();
   for(const batch of batches){const queued=await first(db,"SELECT count(*) count FROM dm_check_jobs WHERE batch_id=? AND state IN('QUEUED','RETRY_PENDING')",batch.id);const leased=await first(db,"SELECT count(*) count FROM dm_check_jobs j JOIN dm_job_attempts a ON a.id=j.active_attempt_id WHERE j.batch_id=? AND j.state='LEASED' AND a.state='LEASED' AND a.send_started_at IS NULL AND a.sms_sent_at IS NULL",batch.id);const active=await first(db,"SELECT count(*) count FROM dm_check_jobs WHERE batch_id=? AND state IN('SENDING','AWAITING_REPLY','AMBIGUOUS')",batch.id);
    await db.batch([db.prepare("UPDATE dm_check_jobs SET state='CANCELLED',active_attempt_id=NULL,updated_at=? WHERE batch_id=? AND state IN('QUEUED','RETRY_PENDING')").bind(n,batch.id),db.prepare("UPDATE dm_job_attempts SET state='REJECTED',completed_at=?,failure_code='ADMIN_GLOBAL_QUEUE_RESET' WHERE state='LEASED' AND send_started_at IS NULL AND sms_sent_at IS NULL AND id IN(SELECT active_attempt_id FROM dm_check_jobs WHERE batch_id=? AND state='LEASED')").bind(n,batch.id),db.prepare("UPDATE dm_check_jobs SET state='CANCELLED',active_attempt_id=NULL,updated_at=? WHERE batch_id=? AND state='LEASED' AND (active_attempt_id IS NULL OR active_attempt_id IN(SELECT id FROM dm_job_attempts WHERE state='REJECTED' AND failure_code='ADMIN_GLOBAL_QUEUE_RESET') OR NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.id=dm_check_jobs.active_attempt_id AND (a.send_started_at IS NOT NULL OR a.sms_sent_at IS NOT NULL OR a.state IN('SENDING','AWAITING_REPLY','AMBIGUOUS'))))").bind(n,batch.id),db.prepare("UPDATE dm_check_batches SET cancellation_requested_at=COALESCE(cancellation_requested_at,?),cancelled_by_user_id=?,cancellation_reason='Global administrator queue reset; unsent work cancelled, submitted or uncertain SMS preserved',updated_at=? WHERE id=?").bind(n,me.id,n,batch.id),db.prepare("INSERT INTO dm_user_notifications(user_id,batch_id,title,message,action_required,created_at) VALUES(?,?,'SMS check queue reset', ?, ?, ?)").bind(batch.requested_by_user_id,batch.id,"Administrator reset the queue. "+Number(queued?.count||0)+Number(leased?.count||0)+" unsent item(s) were cancelled. "+Number(active?.count||0)+" submitted or uncertain item(s) remain protected while their original SMS/reply state is resolved. Refresh SMS Checker History. If an SMS was already submitted, do not query that device again until its original reply window and the shared four-minute safety cooldown have elapsed.",Number(active?.count||0)>0?1:0,n)]);
    cancelled+=Number(queued?.count||0)+Number(leased?.count||0);protectedCount+=Number(active?.count||0);notified++;await refreshBatch(db,batch.id);
   }
   await run(db,"INSERT INTO dm_gateway_audit_events(actor_user_id,event_type,details,created_at) VALUES(?,?,?,?)",me.id,"ADMIN_GLOBAL_QUEUE_RESET",JSON.stringify({batches:notified,cancelled_unsent:cancelled,protected_inflight_or_uncertain:protectedCount}),n);return response({reset:true,batches:notified,cancelled_unsent:cancelled,protected_inflight_or_uncertain:protectedCount,sender_notifications:notified,note:"Already-submitted SMS cannot be recalled; original reply windows and shared cooldown remain in force."},200,origin);
  }
  if(m==="POST"&&p==="/v1/operator/gateways/prune-stale"){
   const me=await authUser(req,env),operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);if(!operator||operator.active!==1)throw new ApiError(403,"Controller operator role required");const b=await readBody(req);if(!onlyKeys(b,["confirmation"])||b.confirmation!=="REMOVE STALE GATEWAYS")throw new ApiError(400,"Type REMOVE STALE GATEWAYS to confirm this operation");
   const stale=await all(db,"SELECT g.id,g.display_name FROM dm_gateways g WHERE g.revoked_at IS NULL AND (g.heartbeat_at IS NULL OR g.heartbeat_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-24 hours') OR g.health_state='OFFLINE') AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))");const n=now();
   for(const g of stale){await db.batch([db.prepare("UPDATE dm_gateways SET revoked_at=?,accept_pool_jobs=0,health_state='OFFLINE',quarantined_reason='Removed by administrator: stale gateway',updated_at=? WHERE id=? AND revoked_at IS NULL").bind(n,n,g.id),db.prepare("INSERT INTO dm_gateway_audit_events(gateway_id,actor_user_id,event_type,details,created_at) VALUES(?,?,?,?,?)").bind(g.id,me.id,"ADMIN_STALE_GATEWAY_REVOKED",JSON.stringify({display_name:g.display_name,policy:"24-hour stale/offline; no active or uncertain attempt"}),n)]);}
   return response({removed:stale.length,gateways:stale.map(g=>({id:g.id,display_name:g.display_name})),skipped_active_or_uncertain:true},200,origin);
  }
  if(m==="POST"&&p==="/v1/operator/database/factory-reset"){
   const me=await authUser(req,env),operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);if(!operator||operator.active!==1)throw new ApiError(403,"Controller operator role required");const b=await readBody(req);if(!onlyKeys(b,["confirmation"])||b.confirmation!=="FACTORY RESET DEVMONITOR")throw new ApiError(400,"Type FACTORY RESET DEVMONITOR to confirm this destructive operation");const n=now();
   const deletes=["dm_gateway_quality_events","dm_gateway_attempt_cancellations","dm_daily_sms_results","dm_job_attempts","dm_check_jobs","dm_check_batches","dm_batch_gateway_exclusions","dm_gateway_pairing_codes","dm_gateway_quality_state","dm_gateway_health_events","dm_tenant_queue_snapshots","dm_tenant_device_access","dm_tenant_memberships","dm_tenant_dispatch_state","dm_requester_dispatch_state","dm_gateways","dm_tenants","dm_gateway_enrollment_limits","dm_gateway_audit_events","dm_user_notifications"];
   const stmts=deletes.map(t=>db.prepare("DELETE FROM "+t));stmts.push(db.prepare("DELETE FROM sqlite_sequence WHERE name IN ('dm_gateway_audit_events','dm_gateway_health_events','dm_tenant_queue_snapshots','dm_gateway_quality_events','dm_user_notifications')"));stmts.push(db.prepare("UPDATE dm_gateway_dispatch_state SET active_user_id=NULL,last_user_id=NULL,turn_started_at=NULL,quiet_until=NULL,priority_user_id=NULL,priority_gateway_id=NULL,updated_at=? WHERE singleton_id=1").bind(n));stmts.push(db.prepare("DELETE FROM dm_users WHERE id NOT IN (SELECT user_id FROM dm_controller_operators)"));await db.batch(stmts);return response({factory_reset:true,preserved:"Authenticated active controller administrator account and operator role",deleted_tables:deletes,system_state:"NEW"},200,origin);
  }
  if(m==="POST"&&p==="/v1/client/check-batches"){
   const me=await authUser(req,env),b=await readBody(req),key=req.headers.get("Idempotency-Key");if(b.app_version!=null&&!validText(b.app_version,40,0))throw new ApiError(400,"Invalid app_version");if(!onlyKeys(b,["tenant_id","preferred_gateway_id","gateway_ids","devices","app_version"])||!validId(b.tenant_id)||!Array.isArray(b.devices)||b.devices.length<1||b.devices.length>100||!validText(key,128,12))throw new ApiError(400,"Invalid tenant, devices or Idempotency-Key");
   if(b.preferred_gateway_id!=null&&b.gateway_ids!=null)throw new ApiError(400,"Choose preferred_gateway_id or gateway_ids, not both");
   const workerIds=b.gateway_ids==null?[]:b.gateway_ids;if(!Array.isArray(workerIds)||workerIds.length>10||new Set(workerIds).size!==workerIds.length||workerIds.some((id:any)=>!validId(id)))throw new ApiError(400,"gateway_ids must contain up to ten unique Gateway IDs");
   await membership(db,b.tenant_id,me.id);if(b.preferred_gateway_id&&(!validId(b.preferred_gateway_id)||!await first(db,"SELECT id FROM dm_gateways WHERE id=? AND owner_user_id=? AND revoked_at IS NULL",b.preferred_gateway_id,me.id)))throw new ApiError(403,"Preferred Gateway is unavailable");
   if(workerIds.length){const eligible=await all(db,"SELECT g.id FROM dm_gateways g WHERE g.revoked_at IS NULL AND g.id IN ("+workerIds.map(()=>"?").join(",")+") AND 1=1",...workerIds);if(eligible.length!==workerIds.length)throw new ApiError(403,"One or more selected Gateways are unavailable");}
   if(b.devices.some((x:R)=>!x||typeof x!=="object"||Array.isArray(x)||!onlyKeys(x,["device_id","query_profile"])))throw new ApiError(400,"Unexpected device request field");const devices=b.devices.map((x:R)=>({device_id:typeof x.device_id==="string"?x.device_id.trim():"",query_profile:x.query_profile}));if(devices.some((x:R)=>!validText(x.device_id,128)||!validText(x.query_profile,64))||new Set(devices.map((x:R)=>x.device_id)).size!==devices.length)throw new ApiError(400,"Device IDs must be unique and query profiles are required");
   const grantSql="SELECT canonical_device_id FROM dm_tenant_device_access WHERE tenant_id=? AND access_state='ACTIVE' AND canonical_device_id IN ("+devices.map(()=>"?").join(",")+")";const grants=await all(db,grantSql,b.tenant_id,...devices.map((d:R)=>d.device_id));if(grants.length!==devices.length)throw new ApiError(403,"One or more devices are not authorized for this tenant");
   const fingerprintPayload:R={tenant_id:b.tenant_id,preferred_gateway_id:b.preferred_gateway_id||null,devices,app_version:b.app_version||null};if(workerIds.length)fingerprintPayload.gateway_ids=workerIds;const fingerprint=await digest(JSON.stringify(fingerprintPayload));
   const old=await first(db,"SELECT id,request_fingerprint,status,total_jobs FROM dm_check_batches WHERE tenant_id=? AND requested_by_user_id=? AND client_idempotency_key=?",b.tenant_id,me.id,key);if(old){if(old.request_fingerprint!==fingerprint)throw new ApiError(409,"Idempotency key reused with different request");return response({batch_id:old.id,status:old.status,total_jobs:old.total_jobs,replayed:true},200,origin)}
   const bid=uid(),n=now(),stmts=[db.prepare("INSERT INTO dm_check_batches(id,tenant_id,requested_by_user_id,client_idempotency_key,app_edition,app_version,total_jobs,request_fingerprint,created_at,updated_at) VALUES(?,?,?,?,'GATEWAY',?,?,?,?,?)").bind(bid,b.tenant_id,me.id,key,b.app_version||null,devices.length,fingerprint,n,n)];
   const initialPreferences=initialWorkerPreferences(devices,workerIds);for(let i=0;i<devices.length;i++){const d=devices[i],preferred=initialPreferences[i]||(b.preferred_gateway_id||null);stmts.push(db.prepare("INSERT INTO dm_check_jobs(id,batch_id,tenant_id,requested_by_user_id,canonical_device_id,query_profile,preferred_gateway_id,enqueued_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)").bind(uid(),bid,b.tenant_id,me.id,d.device_id,d.query_profile,preferred,n,n));}
   try{await db.batch(stmts)}catch{const replay=await first(db,"SELECT id,request_fingerprint,status,total_jobs FROM dm_check_batches WHERE tenant_id=? AND requested_by_user_id=? AND client_idempotency_key=?",b.tenant_id,me.id,key);if(replay&&replay.request_fingerprint===fingerprint)return response({batch_id:replay.id,status:replay.status,total_jobs:replay.total_jobs,replayed:true},200,origin);throw new ApiError(409,"Batch creation conflicted with existing tenant or device data")}
   const preferredIds=[...workerIds,...(b.preferred_gateway_id?[b.preferred_gateway_id]:[])];
   const extraGatewayClause=preferredIds.length?" OR gw.id IN ("+preferredIds.map(()=>"?").join(",")+")":"";
   const eligibleGateways=await all(db,"SELECT gw.id,gw.owner_user_id FROM dm_gateways gw LEFT JOIN dm_gateway_quality_state q ON q.gateway_id=gw.id WHERE gw.revoked_at IS NULL AND gw.health_state<>'QUARANTINED' AND gw.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND (gw.owner_user_id=? OR gw.accept_pool_jobs=1"+extraGatewayClause+") AND COALESCE(q.quality_state,'HEALTHY')<>'SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until<=strftime('%Y-%m-%dT%H:%M:%fZ','now')) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts a WHERE a.gateway_id=gw.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))",me.id,...preferredIds);
   if(eligibleGateways.length){const challengeExpiry=new Date(Date.now()+15000).toISOString();await db.batch(eligibleGateways.map((gw:any)=>db.prepare("INSERT INTO dm_gateway_readiness_challenges(id,batch_id,gateway_id,state,issued_at,expires_at) VALUES(?,?,?,'PENDING',?,?)").bind(uid(),bid,gw.id,n,challengeExpiry)));}
   const ownerGateway=eligibleGateways.find((gw:any)=>gw.owner_user_id===me.id);
   if(ownerGateway){
    await run(db,"INSERT OR IGNORE INTO dm_gateway_dispatch_state(singleton_id,updated_at) VALUES(1,?)",n);
    await run(db,"UPDATE dm_gateway_dispatch_state SET priority_user_id=?,priority_gateway_id=?,updated_at=? WHERE singleton_id=1 AND (priority_user_id IS NULL OR priority_user_id=?)",me.id,ownerGateway.id,n,me.id);
   }
   await rebalance(db);return response({batch_id:bid,status:"QUEUED",total_jobs:devices.length,replayed:false,initial_distribution:workerIds.length?"EQUAL_PER_WORKER":"SERVER_ADAPTIVE",initial_workers:workerIds.length,readiness_challenge_workers:eligibleGateways.length},202,origin)
  }
  const workerAction=p.match(/^\/v1\/client\/check-batches\/([0-9a-f-]+)\/workers\/([0-9a-f-]+)\/(cancel|move)$/i);
  if(workerAction&&m==="POST"){
   const me=await authUser(req,env),bid=workerAction[1],source=workerAction[2],action=workerAction[3],batch=await first(db,"SELECT id,tenant_id FROM dm_check_batches WHERE id=? AND requested_by_user_id=?",bid,me.id);
   if(!batch)throw new ApiError(404,"Batch not found");
   const sourceGateway=await first(db,"SELECT id FROM dm_gateways WHERE id=? AND owner_user_id=? AND revoked_at IS NULL",source,me.id);
   if(!sourceGateway)throw new ApiError(404,"Gateway not owned by this account");
   let target:string|null=null;
   if(action==="move"){
    const body=await readBody(req);if(!onlyKeys(body,["target_gateway_id"])||!validId(body.target_gateway_id)||body.target_gateway_id===source)throw new ApiError(400,"A different target_gateway_id is required");
    const targetGateway=await first(db,"SELECT id FROM dm_gateways WHERE id=? AND owner_user_id=? AND revoked_at IS NULL",body.target_gateway_id,me.id);
    if(!targetGateway)throw new ApiError(404,"Target Gateway not owned by this account");target=body.target_gateway_id;
   }
   const n=now(),reason=action==="cancel"?"USER_STOPPED_WORKER":"USER_MOVED_WORKER";
   await run(db,"INSERT OR IGNORE INTO dm_batch_gateway_exclusions(batch_id,gateway_id,requested_by_user_id,reason,created_at) VALUES(?,?,?,?,?)",bid,source,me.id,reason,n);
   if(action==="cancel")await run(db,"UPDATE dm_batch_gateway_exclusions SET reason=?,created_at=? WHERE batch_id=? AND gateway_id=? AND reason!='USER_STOPPED_WORKER'",reason,n,bid,source);
   const released=await db.batch([
    db.prepare("UPDATE dm_job_attempts SET state='REJECTED',completed_at=?,failure_code='WORKER_STOPPED_BEFORE_SEND' WHERE gateway_id=? AND job_id IN(SELECT id FROM dm_check_jobs WHERE batch_id=?) AND state='LEASED' AND send_started_at IS NULL AND sms_sent_at IS NULL").bind(n,source,bid),
    db.prepare("UPDATE dm_check_jobs SET state='RETRY_PENDING',last_failed_gateway_id=?,preferred_gateway_id=?,active_attempt_id=NULL,updated_at=? WHERE batch_id=? AND state='LEASED' AND active_attempt_id IN(SELECT id FROM dm_job_attempts WHERE job_id=dm_check_jobs.id AND gateway_id=? AND state='REJECTED' AND failure_code='WORKER_STOPPED_BEFORE_SEND')").bind(source,target,n,bid,source),
    db.prepare("UPDATE dm_check_jobs SET preferred_gateway_id=?,updated_at=? WHERE batch_id=? AND state IN('QUEUED','RETRY_PENDING') AND (preferred_gateway_id=? OR preferred_gateway_id IS NULL)").bind(target,n,bid,source)
   ]);
    const active=await first(db,"SELECT count(*) n FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=? AND a.state IN('SENDING','AWAITING_REPLY','AMBIGUOUS')",bid,source);
    const confirmedSent=await first(db,"SELECT count(*) n FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=? AND a.state='AWAITING_REPLY' AND j.state='AWAITING_REPLY' AND a.send_started_at IS NOT NULL AND a.sms_sent_at IS NOT NULL",bid,source);
    const uncertain=await first(db,"SELECT count(*) n FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=? AND (a.state IN('SENDING','AMBIGUOUS') OR j.state IN('SENDING','AMBIGUOUS') OR (a.state='AWAITING_REPLY' AND (a.send_started_at IS NULL OR a.sms_sent_at IS NULL)))",bid,source);
    let cooldownUntil:string|null=null;
    if(action==="cancel"&&(confirmedSent?.n||0)>0){
     const exclusion=await first(db,"SELECT created_at FROM dm_batch_gateway_exclusions WHERE batch_id=? AND gateway_id=?",bid,source);
     cooldownUntil=new Date(Date.parse(exclusion?.created_at||n)+CANCELLATION_SAFETY_COOLDOWN_MS).toISOString();
     await extendGlobalDispatchCooldown(db,cooldownUntil);
    }
    if(action==="cancel"&&(uncertain?.n||0)>0){
     await run(db,"UPDATE dm_gateways SET health_state='QUARANTINED',quarantined_reason='Worker stopped while SMS submission state was uncertain',accept_pool_jobs=0,updated_at=? WHERE id=?",n,source);
    }
    await rebalance(db);
    return response({batch_id:bid,worker_gateway_id:source,action:target?"MOVE_UNSTARTED":"CANCEL_FUTURE_CLAIMS",target_gateway_id:target,pre_send_attempts_released:released[0].meta.changes||0,active_attempts_preserved:active?.n||0,confirmed_sent_attempts:confirmedSent?.n||0,uncertain_attempts:uncertain?.n||0,unstarted_work_released:true,cooldown_until:cooldownUntil,cooldown_seconds:cooldownUntil?Math.max(0,Math.ceil((Date.parse(cooldownUntil)-Date.now())/1000)):0,note:(confirmedSent?.n||0)>0?"Unstarted work was released. Confirmed-sent SMS attempts remain with their original Gateway and a shared four-minute cancellation safety cooldown is active.":(uncertain?.n||0)>0?"Unstarted work was released. Uncertain SMS attempts remain protected and the source Gateway was quarantined; no confirmed-send cooldown was inferred.":"Unstarted work was released; no confirmed-sent SMS cooldown was required."},200,origin);
  }
  const bm=p.match(/^\/v1\/client\/check-batches\/([0-9a-f-]+)(?:\/(queue|cancel))?$/i);
  if(bm&&m==="GET"){const me=await authUser(req,env),t=u.searchParams.get("tenant_id"),bid=bm[1];if(!validId(t))throw new ApiError(400,"tenant_id is required");await membership(db,t,me.id);await expireAmbiguousQuarantines(db,now());if(bm[2]==="queue")await rebalance(db);const b=await first(db,"SELECT * FROM dm_check_batches WHERE id=? AND tenant_id=? AND requested_by_user_id=?",bid,t,me.id);if(!b)throw new ApiError(404,"Batch not found");const jobs=await all(db,"SELECT id,canonical_device_id,query_profile,state,attempt_count,enqueued_at,updated_at,failure_code,quarantine_started_at,quarantine_expires_at FROM dm_check_jobs WHERE batch_id=? ORDER BY enqueued_at,id",bid);if(bm[2]!=="queue")return response({batch:b,jobs},200,origin);const workers=await all(db,"SELECT g.id gateway_id,g.display_name,g.health_state,g.heartbeat_at,(SELECT rc.state FROM dm_gateway_readiness_challenges rc WHERE rc.batch_id=? AND rc.gateway_id=g.id ORDER BY rc.issued_at DESC LIMIT 1) readiness_challenge_state,(SELECT rc.responded_at FROM dm_gateway_readiness_challenges rc WHERE rc.batch_id=? AND rc.gateway_id=g.id ORDER BY rc.issued_at DESC LIMIT 1) readiness_responded_at,(SELECT rc.expires_at FROM dm_gateway_readiness_challenges rc WHERE rc.batch_id=? AND rc.gateway_id=g.id ORDER BY rc.issued_at DESC LIMIT 1) readiness_challenge_expires_at,g.accept_pool_jobs,g.sms_permission_ready,g.inbox_read_ready,g.telephony_ready,g.network_ready,COALESCE(q.quality_state,'HEALTHY') quality_state,q.suspended_until,(SELECT count(*) FROM dm_check_jobs j WHERE j.batch_id=? AND j.preferred_gateway_id=g.id AND j.state IN('QUEUED','RETRY_PENDING')) waiting_devices,(SELECT count(*) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=g.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) active_devices,(SELECT count(*) FROM dm_job_attempts ga WHERE ga.gateway_id=g.id AND ga.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) global_active_devices,(SELECT count(*) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=g.id AND a.state='COMPLETED') completed_devices,(SELECT count(*) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=g.id AND a.failure_code='UNUSABLE_RESULT') unusable_devices,(SELECT avg((julianday(a.reply_received_at)-julianday(a.sms_sent_at))*86400.0) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=g.id AND a.reply_received_at IS NOT NULL AND a.sms_sent_at IS NOT NULL) observed_reply_seconds,(SELECT count(*) FROM dm_batch_gateway_exclusions ex WHERE ex.batch_id=? AND ex.gateway_id=g.id) excluded_from_batch FROM dm_gateways g LEFT JOIN dm_gateway_quality_state q ON q.gateway_id=g.id WHERE g.revoked_at IS NULL AND (g.owner_user_id=? OR EXISTS(SELECT 1 FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.gateway_id=g.id) OR EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=? AND j.preferred_gateway_id=g.id) OR g.accept_pool_jobs=1) ORDER BY g.created_at",bid,bid,bid,bid,bid,bid,bid,bid,bid,me.id,bid,bid);const dispatch=await dispatchSnapshot(db);const workerAvailable=workers.some((w:any)=>w.health_state!=="QUARANTINED"&&w.quality_state!=="SUSPENDED"&&w.global_active_devices===0&&w.readiness_challenge_state==="READY"&&w.readiness_challenge_expires_at&&Date.parse(w.readiness_challenge_expires_at)>Date.now()&&w.heartbeat_at&&Date.now()-Date.parse(w.heartbeat_at)<=60000);const a=(b.assigned_gateway_id?await first(db,"SELECT count(DISTINCT b.id) requests,count(j.id) devices FROM dm_check_batches b JOIN dm_check_jobs j ON j.batch_id=b.id WHERE b.assigned_gateway_id=? AND b.id<>? AND b.created_at<? AND b.cancellation_requested_at IS NULL AND j.state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')",b.assigned_gateway_id,bid,b.created_at):await first(db,"SELECT count(DISTINCT b.id) requests,count(j.id) devices FROM dm_check_batches b JOIN dm_check_jobs j ON j.batch_id=b.id WHERE b.assigned_gateway_id IS NULL AND b.id<>? AND (b.created_at,b.id)<(?,?) AND b.cancellation_requested_at IS NULL AND j.state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')",bid,b.created_at,bid))||{requests:0,devices:0};const g=b.assigned_gateway_id?await first(db,"SELECT display_name,health_state,heartbeat_at,sms_permission_ready,inbox_read_ready,telephony_ready,network_ready FROM dm_gateways WHERE id=?",b.assigned_gateway_id):null;const global=await first(db,"SELECT count(*) n FROM dm_check_jobs WHERE state IN ('QUEUED','RETRY_PENDING','LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')");const waiting=jobs.filter(x=>["QUEUED","RETRY_PENDING"].includes(x.state)).length,active=jobs.filter(x=>["LEASED","SENDING","AWAITING_REPLY","AMBIGUOUS"].includes(x.state)).length,done=jobs.filter(x=>x.state==="COMPLETED").length,failed=jobs.filter(x=>x.state==="FAILED").length,cancelled=jobs.filter(x=>x.state==="CANCELLED").length,fallback=jobs.some(x=>/partner/i.test(x.query_profile))?180:120,available=workerAvailable,terminal=["COMPLETED","PARTIAL","FAILED","CANCELLED"].includes(b.status);const measured=b.assigned_gateway_id?await first(db,"SELECT avg((julianday(reply_received_at)-julianday(sms_sent_at))*86400.0) seconds FROM dm_job_attempts WHERE gateway_id=? AND sms_sent_at IS NOT NULL AND reply_received_at IS NOT NULL AND reply_received_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 days')",b.assigned_gateway_id):null,rate=measured?.seconds||fallback;return response({batch_id:bid,status:b.status,gateway_id:b.assigned_gateway_id,gateway_name:g?.display_name||null,gateway_available:!!available,queue_position_on_gateway:terminal?null:a.requests+1,requests_ahead_on_gateway:a.requests,devices_ahead_on_gateway:a.devices,global_pending_devices:global?.n||0,total_devices:jobs.length,completed_devices:done,failed_devices:failed,cancelled_devices:cancelled,waiting_devices:waiting,active_devices:active,remaining_devices:waiting+active,estimated_start_seconds:available?(active||done?0:Math.round(a.devices*rate)):null,estimated_completion_seconds:available?Math.round((a.devices+waiting+active)*rate):null,estimate_basis:measured?.seconds?"30-day average reply time for this Gateway":"120s Standard / 180s Partner fallback",workers:workers.map((w:any)=>({...w,worker_status:w.excluded_from_batch>0?"CANCELLED":w.quality_state==="SUSPENDED"?"SUSPENDED":w.quality_state==="PROBATION"?"PROBATION":w.quality_state==="SUSPECT"?"SUSPECT":w.health_state==="QUARANTINED"?"QUARANTINED":!w.heartbeat_at||Date.now()-Date.parse(w.heartbeat_at)>60000?"OFFLINE":w.global_active_devices>0?"BUSY":w.readiness_challenge_state==="READY"?"READY":w.readiness_challenge_state==="NOT_READY"?"NOT_READY":w.readiness_challenge_state==="PENDING"&&w.readiness_challenge_expires_at&&Date.parse(w.readiness_challenge_expires_at)>Date.now()?"CHECKING_READINESS":"WAITING_FOR_READINESS_CHECK"})),worker_count:workers.length,dispatch_state:dispatch,inter_user_quiet_until:dispatch.quiet_until,inter_user_retry_after_seconds:dispatch.retry_after_seconds,cancellation_requested_at:b.cancellation_requested_at,cancelled_at:b.cancelled_at,cancellation_reason:b.cancellation_reason},200,origin)}
  if(bm&&m==="POST"&&bm[2]==="cancel"){
   const me=await authUser(req,env),t=u.searchParams.get("tenant_id"),bid=bm[1],b=(await req.json().catch(()=>({}))) as R;
   if(!onlyKeys(b,["reason"]))throw new ApiError(400,"Unexpected cancellation field");
   if(!validId(t))throw new ApiError(400,"tenant_id is required");
   if(!await first(db,"SELECT id FROM dm_check_batches WHERE id=? AND tenant_id=? AND requested_by_user_id=?",bid,t,me.id))throw new ApiError(404,"Batch not found");
   const n=now(),reason=validText(b.reason,240,0)?b.reason.trim():"Batch cancellation requested";
   const previousCancellation=await first(db,"SELECT cancellation_requested_at FROM dm_check_batches WHERE id=?",bid);
   const cancellationStartedAt=previousCancellation?.cancellation_requested_at||n;
   const confirmedSent=await all(db,"SELECT a.id attempt_id FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND a.state='AWAITING_REPLY' AND j.state='AWAITING_REPLY' AND a.send_started_at IS NOT NULL AND a.sms_sent_at IS NOT NULL",bid);
   const cooldownUntil=confirmedSent.length>0?new Date(Date.parse(cancellationStartedAt)+CANCELLATION_SAFETY_COOLDOWN_MS).toISOString():null;
   await db.batch([
    db.prepare("UPDATE dm_check_batches SET cancellation_requested_at=COALESCE(cancellation_requested_at,?),cancellation_reason=COALESCE(cancellation_reason,?),cancelled_by_user_id=?,updated_at=? WHERE id=?").bind(n,reason,me.id,n,bid),
    db.prepare("INSERT OR IGNORE INTO dm_gateway_attempt_cancellations(attempt_id,job_id,gateway_id,outcome,reason,cooldown_until,created_at) SELECT a.id,a.job_id,a.gateway_id,CASE WHEN a.state='LEASED' AND j.state='LEASED' AND a.send_started_at IS NULL AND a.sms_sent_at IS NULL THEN 'CANCELLED_BEFORE_SEND' WHEN a.state='AWAITING_REPLY' AND j.state='AWAITING_REPLY' AND a.send_started_at IS NOT NULL AND a.sms_sent_at IS NOT NULL THEN 'CANCELLED_AFTER_SEND' WHEN a.state IN('SENDING','AMBIGUOUS') OR j.state IN('SENDING','AMBIGUOUS') THEN 'BLOCKED_QUARANTINED' END,?,CASE WHEN a.state='AWAITING_REPLY' AND j.state='AWAITING_REPLY' AND a.send_started_at IS NOT NULL AND a.sms_sent_at IS NOT NULL THEN ? ELSE NULL END,? FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.batch_id=? AND j.active_attempt_id=a.id AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')").bind(reason,cooldownUntil,n,bid),
    db.prepare("UPDATE dm_job_attempts SET state='REJECTED',completed_at=?,failure_code='USER_CANCELLED_BEFORE_SEND' WHERE state='LEASED' AND send_started_at IS NULL AND sms_sent_at IS NULL AND id IN(SELECT c.attempt_id FROM dm_gateway_attempt_cancellations c JOIN dm_check_jobs j ON j.id=c.job_id WHERE j.batch_id=? AND c.outcome='CANCELLED_BEFORE_SEND')").bind(n,bid),
    db.prepare("UPDATE dm_check_jobs SET state='CANCELLED',active_attempt_id=NULL,updated_at=? WHERE batch_id=? AND state='LEASED' AND active_attempt_id IN(SELECT c.attempt_id FROM dm_gateway_attempt_cancellations c WHERE c.job_id=dm_check_jobs.id AND c.outcome='CANCELLED_BEFORE_SEND')").bind(n,bid),
    db.prepare("UPDATE dm_check_jobs SET state='CANCELLED',active_attempt_id=NULL,updated_at=? WHERE batch_id=? AND state IN('QUEUED','RETRY_PENDING')").bind(n,bid),
    db.prepare("UPDATE dm_gateways SET health_state='QUARANTINED',quarantined_reason='Batch cancelled while SMS submission state was uncertain',accept_pool_jobs=0,updated_at=? WHERE id IN(SELECT gateway_id FROM dm_gateway_attempt_cancellations WHERE job_id IN(SELECT id FROM dm_check_jobs WHERE batch_id=?) AND outcome='BLOCKED_QUARANTINED')").bind(n,bid)
   ]);
   if(cooldownUntil){
    await run(db,"UPDATE dm_gateway_attempt_cancellations SET cooldown_until=CASE WHEN cooldown_until IS NULL OR cooldown_until<? THEN ? ELSE cooldown_until END WHERE job_id IN(SELECT id FROM dm_check_jobs WHERE batch_id=?) AND outcome='CANCELLED_AFTER_SEND'",cooldownUntil,cooldownUntil,bid);
    await extendGlobalDispatchCooldown(db,cooldownUntil);
   }
   await refreshBatch(db,bid);
   const batchState=await first(db,"SELECT status,cancellation_requested_at FROM dm_check_batches WHERE id=?",bid);
   if(!batchState)throw new ApiError(500,"Batch cancellation state could not be read");
   const jobs=await all(db,"SELECT state FROM dm_check_jobs WHERE batch_id=?",bid);
   const activeStates=["LEASED","SENDING","AWAITING_REPLY","AMBIGUOUS"];
   const inFlight=jobs.filter(x=>activeStates.includes(x.state)).length;
   const uncertain=jobs.filter(x=>["SENDING","AMBIGUOUS"].includes(x.state)).length;
   return response({
    batch_id:bid,status:batchState.status,total_devices:jobs.length,
    completed_devices:jobs.filter(x=>x.state==="COMPLETED").length,
    cancelled_devices:jobs.filter(x=>x.state==="CANCELLED").length,
    in_flight_devices:inFlight,uncertain_attempts:uncertain,
    confirmed_sent_cancellations:confirmedSent.length,
    cancellation_requested:!!batchState.cancellation_requested_at,
    cooldown_until:cooldownUntil,
    cooldown_seconds:cooldownUntil?Math.max(0,Math.ceil((Date.parse(cooldownUntil)-Date.now())/1000)):0,
    note:confirmedSent.length>0?"Unstarted work, including pre-send leases, was cancelled. Confirmed-sent attempts remain tied to their original Gateway and a shared four-minute cancellation safety cooldown is active; late replies are not reassigned.":uncertain>0?"Unstarted work, including pre-send leases, was cancelled. Uncertain SENDING/AMBIGUOUS attempts remain protected and their Gateways are quarantined; no confirmed-send cooldown was inferred.":"Unstarted work, including pre-send leases, was cancelled; no confirmed-sent SMS attempt remains in flight."
   },200,origin);
  }
  const dr=p.match(/^\/v1\/client\/devices\/([^/]+)\/(latest|history)$/);
  if(dr&&m==="GET"){const me=await authUser(req,env),t=u.searchParams.get("tenant_id"),device=decodeURIComponent(dr[1]);if(!validId(t))throw new ApiError(400,"tenant_id is required");await membership(db,t,me.id);if(!await first(db,"SELECT 1 ok FROM dm_tenant_device_access WHERE tenant_id=? AND canonical_device_id=? AND access_state='ACTIVE'",t,device))throw new ApiError(404,"Tenant or device not found");if(dr[2]==="latest"){const x=await first(db,"SELECT canonical_device_id,business_date,checked_at,received_at,values_json,parser_version,gateway_id,job_id,attempt_id FROM dm_daily_sms_results WHERE tenant_id=? AND canonical_device_id=? ORDER BY checked_at DESC LIMIT 1",t,device);if(!x)throw new ApiError(404,"No cached result is available");x.values_json=JSON.parse(x.values_json);return response(x,200,origin)}const from=u.searchParams.get("from"),to=u.searchParams.get("to"),days=(Date.parse(to||"")-Date.parse(from||""))/86400000;if(!from||!to||!Number.isFinite(days)||days<0||days>62)throw new ApiError(400,"History range must be within 62 days");const rows=await all(db,"SELECT canonical_device_id,business_date,checked_at,received_at,values_json,parser_version,gateway_id,job_id,attempt_id FROM dm_daily_sms_results WHERE tenant_id=? AND canonical_device_id=? AND business_date BETWEEN ? AND ? ORDER BY business_date",t,device,from,to);return response({device_id:device,results:rows.map(x=>({...x,values_json:JSON.parse(x.values_json)}))},200,origin)}
  if(m==="POST"&&p==="/v1/client/tenants"){
   const me=await authUser(req,env),b=await readBody(req);
   if(!onlyKeys(b,["display_name"])||!validText(b.display_name,80))throw new ApiError(400,"display_name required");
   const tenantId=uid(),n=now();
   await db.batch([
    db.prepare("INSERT INTO dm_tenants(id,display_name,created_at) VALUES(?,?,?)").bind(tenantId,b.display_name.trim(),n),
    db.prepare("INSERT INTO dm_tenant_memberships(tenant_id,user_id,role,created_at) VALUES(?,?, 'OWNER', ?)").bind(tenantId,me.id,n)
   ]);
   return response({tenant_id:tenantId,display_name:b.display_name.trim(),role:"OWNER"},201,origin);
  }
  const grantDevices=p.match(/^\/v1\/client\/tenants\/([0-9a-f-]+)\/devices$/i);
  if(grantDevices&&m==="POST"){
   const me=await authUser(req,env),tenantId=grantDevices[1],b=await readBody(req);
   if(!validId(tenantId)||!Array.isArray(b.devices)||b.devices.length<1||b.devices.length>500||!onlyKeys(b,["devices"])||b.devices.some((x:any)=>typeof x!=="string"||!validText(x,128)))throw new ApiError(400,"Provide 1 to 500 valid device IDs");
   const mem=await membership(db,tenantId,me.id);
   if(!["OWNER","ADMIN"].includes(mem.role))throw new ApiError(403,"Tenant administrator access required");
   const devices=[...new Set(b.devices.map((x:string)=>x.trim()))];
   const n=now();
   await db.batch(devices.map((device:string)=>db.prepare("INSERT INTO dm_tenant_device_access(tenant_id,canonical_device_id,access_state,granted_at,updated_at) VALUES(?,?,'ACTIVE',?,?) ON CONFLICT(tenant_id,canonical_device_id) DO UPDATE SET access_state='ACTIVE',updated_at=excluded.updated_at").bind(tenantId,device,n,n)));
   return response({tenant_id:tenantId,granted_devices:devices.length,devices},200,origin);
  }
  if(m==="GET"&&p==="/v1/client/tenants"){
   const me=await authUser(req,env);
   const tenants=await all(db,"SELECT t.id tenant_id,t.display_name,tm.role FROM dm_tenants t JOIN dm_tenant_memberships tm ON tm.tenant_id=t.id WHERE tm.user_id=? ORDER BY t.created_at,t.id",me.id);
   return response({tenants},200,origin);
  }
  const tenantDevices=p.match(/^\/v1\/client\/tenants\/([0-9a-f-]+)\/devices$/i);
  if(tenantDevices&&m==="GET"){
   const me=await authUser(req,env),tenantId=tenantDevices[1];
   if(!validId(tenantId))throw new ApiError(400,"Invalid tenant ID");
   await membership(db,tenantId,me.id);
   const devices=await all(db,"SELECT canonical_device_id,access_state,granted_at,updated_at FROM dm_tenant_device_access WHERE tenant_id=? AND access_state='ACTIVE' ORDER BY canonical_device_id",tenantId);
   return response({tenant_id:tenantId,devices},200,origin);
  }
  const tenantGateways=p.match(/^\/v1\/client\/tenants\/([0-9a-f-]+)\/gateways$/i);
  if(tenantGateways&&m==="GET"){
   const me=await authUser(req,env),tenantId=tenantGateways[1];
   if(!validId(tenantId))throw new ApiError(400,"Invalid tenant ID");
   await membership(db,tenantId,me.id);
 const gateways=await all(db,"SELECT g.id,g.display_name,g.health_state, CASE WHEN g.heartbeat_at IS NULL OR g.heartbeat_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') THEN 'OFFLINE' ELSE g.health_state END effective_health_state, g.accept_pool_jobs,g.app_version,g.sms_permission_ready,g.inbox_read_ready,g.telephony_ready,g.network_ready, g.worker_service_running,g.outbound_sms_enabled,g.selected_sim_ready,g.dispatch_readiness_reported,g.heartbeat_at,g.last_successful_3030_at, (g.owner_user_id=?) is_owner, CASE WHEN g.health_state='READY' AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND g.sms_permission_ready=1 AND g.inbox_read_ready=1 AND g.telephony_ready=1 AND g.network_ready=1 AND g.worker_service_running=1 AND g.outbound_sms_enabled=1 AND g.selected_sim_ready=1 AND g.dispatch_readiness_reported=1 THEN 1 ELSE 0 END worker_ready, CASE WHEN g.health_state='READY' AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND g.sms_permission_ready=1 AND g.inbox_read_ready=1 AND g.telephony_ready=1 AND g.network_ready=1 AND g.worker_service_running=1 AND g.outbound_sms_enabled=1 AND g.selected_sim_ready=1 AND g.dispatch_readiness_reported=1 AND (g.owner_user_id=? OR g.accept_pool_jobs=1) AND NOT EXISTS(SELECT 1 FROM dm_job_attempts busy WHERE busy.gateway_id=g.id AND busy.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) AND COALESCE(q.quality_state,'HEALTHY')<>'SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until<=strftime('%Y-%m-%dT%H:%M:%fZ','now')) THEN 1 ELSE 0 END can_accept_work, (SELECT count(*) FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state IN ('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) active_jobs, (SELECT count(*) FROM dm_check_jobs j WHERE j.state IN ('QUEUED','RETRY_PENDING') AND j.preferred_gateway_id=g.id) waiting_jobs, (SELECT count(*) FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state='COMPLETED' AND COALESCE(a.completed_at,a.created_at)>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-24 hours')) completed_24h, (SELECT count(*) FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.state IN ('SEND_FAILED','TIMED_OUT','AMBIGUOUS','REJECTED') AND COALESCE(a.completed_at,a.created_at)>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-24 hours')) failed_24h, (SELECT avg((julianday(a.reply_received_at)-julianday(a.sms_sent_at))*86400.0) FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.sms_sent_at IS NOT NULL AND a.reply_received_at IS NOT NULL AND a.reply_received_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 days')) average_reply_seconds, COALESCE(q.quality_state,'HEALTHY') quality_state,COALESCE(q.consecutive_valid,0) consecutive_valid,q.suspended_until FROM dm_gateways g LEFT JOIN dm_gateway_quality_state q ON q.gateway_id=g.id WHERE g.revoked_at IS NULL AND (g.accept_pool_jobs=1 OR g.owner_user_id=?) ORDER BY worker_ready DESC,is_owner DESC,g.created_at",me.id,me.id,me.id);
   return response({tenant_id:tenantId,gateways},200,origin);
  }
  if(m==="POST"&&p==="/v1/community/gateways"){
   const b=await readBody(req);
   if(!onlyKeys(b,["display_name","installation_key"])||!validText(b.display_name,80)||typeof b.installation_key!=="string"||!/^[0-9a-f]{64}$/i.test(b.installation_key))throw new ApiError(400,"display_name and a 256-bit installation_key are required");
   const installHash=await digest(b.installation_key),n=now();
   let existing=await first(db,"SELECT id FROM dm_gateways WHERE installation_key_hash=? AND revoked_at IS NULL",installHash);
   if(existing){
    const secret=token();
    await run(db,"UPDATE dm_gateways SET credential_hash=?,display_name=?,accept_pool_jobs=1,updated_at=? WHERE id=? AND installation_key_hash=? AND revoked_at IS NULL",await digest(secret),b.display_name.trim(),n,existing.id,installHash);
    await run(db,"INSERT INTO dm_gateway_audit_events(gateway_id,event_type,details,created_at) VALUES(?,?,?,?)",existing.id,"COMMUNITY_GATEWAY_CREDENTIAL_ROTATED",JSON.stringify({reason:"installation-key-authenticated retry"}),n);
    return response({gateway_id:existing.id,gateway_token:secret,community:true},200,origin);
   }
   const ip=req.headers.get("CF-Connecting-IP")||"unknown";
   const ipHash=await digest(ip),day=n.slice(0,10);
   await run(db,"DELETE FROM dm_gateway_enrollment_limits WHERE bucket_day<date(?, '-30 days')",day);
   await run(db,"INSERT INTO dm_gateway_enrollment_limits(ip_hash,bucket_day,attempts,updated_at) VALUES(?,?,1,?) ON CONFLICT(ip_hash,bucket_day) DO UPDATE SET attempts=attempts+1,updated_at=excluded.updated_at",ipHash,day,n);
   const limit=await first(db,"SELECT attempts FROM dm_gateway_enrollment_limits WHERE ip_hash=? AND bucket_day=?",ipHash,day);
   if((limit?.attempts||0)>5)throw new ApiError(429,"Community gateway enrolment limit reached for this network today. Try again tomorrow.");
   const gid=uid(),secret=token(),owner=uid();
   await run(db,"INSERT INTO dm_users(id,auth_subject) VALUES(?,?)",owner,"community-gateway:"+gid);
   await run(db,"INSERT INTO dm_gateways(id,owner_user_id,display_name,credential_hash,installation_key_hash,accept_pool_jobs,created_at,updated_at) VALUES(?,?,?,?,?,1,?,?)",gid,owner,b.display_name.trim(),await digest(secret),installHash,n,n);
   await run(db,"INSERT INTO dm_gateway_audit_events(actor_user_id,gateway_id,event_type,details,created_at) VALUES(?,?,?, ?,?)",owner,gid,"COMMUNITY_GATEWAY_REGISTERED",JSON.stringify({mode:"COMMUNITY"}),n);
   await rebalance(db);
   return response({gateway_id:gid,gateway_token:secret,community:true},201,origin);
  }
  if(m==="POST"&&p==="/v1/gateway/claim-pairing"){
   const g=await authGateway(req,env),owner=await first(db,"SELECT auth_subject FROM dm_users WHERE id=?",g.owner_user_id);
   if(!owner?.auth_subject?.startsWith("community-gateway:"))throw new ApiError(409,"This Gateway is already claimed by an account");
   if(g.revoked_at)throw new ApiError(404,"Gateway not found");
   const n=now(),digits=new Uint32Array(1);crypto.getRandomValues(digits);
   const code=String(digits[0]%100000000).padStart(8,"0"),expiresAt=new Date(Date.now()+5*60_000).toISOString();
   await run(db,"DELETE FROM dm_gateway_pairing_codes WHERE expires_at<? OR used_at IS NOT NULL",n);
   await run(db,"UPDATE dm_gateway_pairing_codes SET used_at=? WHERE gateway_id=? AND used_at IS NULL",n,g.id);
   await run(db,"INSERT INTO dm_gateway_pairing_codes(id,gateway_id,code_hash,expires_at,created_at) VALUES(?,?,?,?,?)",uid(),g.id,await digest(code),expiresAt,n);
   return response({pairing_code:code,expires_at:expiresAt,qr_payload:"devmonitor-gateway-claim:"+code,gateway_id:g.id},201,origin);
  }
  if(m==="POST"&&p==="/v1/client/gateways/claim"){
   const me=await authUser(req,env),b=await readBody(req);
   if(!onlyKeys(b,["pairing_code"])||typeof b.pairing_code!=="string"||!/^[0-9]{8}$/.test(b.pairing_code))throw new ApiError(400,"Enter the 8-digit Gateway pairing code");
   const n=now(),pair=await first(db,"SELECT id,gateway_id FROM dm_gateway_pairing_codes WHERE code_hash=? AND used_at IS NULL AND expires_at>? ORDER BY created_at DESC LIMIT 1",await digest(b.pairing_code),n);
   if(!pair)throw new ApiError(404,"Pairing code is invalid or expired. Generate a new code on the Gateway phone.");
   const gateway=await first(db,"SELECT g.id,g.display_name,g.owner_user_id,u.auth_subject FROM dm_gateways g JOIN dm_users u ON u.id=g.owner_user_id WHERE g.id=? AND g.revoked_at IS NULL",pair.gateway_id);
   if(!gateway||!gateway.auth_subject?.startsWith("community-gateway:"))throw new ApiError(409,"This Gateway is already claimed or unavailable");
   const result=await db.batch([
    db.prepare("UPDATE dm_gateway_pairing_codes SET used_at=? WHERE id=? AND used_at IS NULL AND expires_at>?").bind(n,pair.id,n),
    db.prepare("UPDATE dm_gateways SET owner_user_id=?,updated_at=? WHERE id=? AND owner_user_id=? AND revoked_at IS NULL").bind(me.id,n,gateway.id,gateway.owner_user_id)
   ]);
   if((result[0]?.meta?.changes||0)!==1||(result[1]?.meta?.changes||0)!==1)throw new ApiError(409,"This pairing code has already been used or the Gateway was claimed by another account");
   await run(db,"INSERT INTO dm_gateway_audit_events(actor_user_id,gateway_id,event_type,details,created_at) VALUES(?,?,?,?,?)",me.id,gateway.id,"COMMUNITY_GATEWAY_CLAIMED",JSON.stringify({claim_method:"one_time_pairing_code"}),n);
   return response({gateway_id:gateway.id,display_name:gateway.display_name,claimed:true},200,origin);
  }
  if(m==="GET"&&p==="/v1/client/gateways"){const me=await authUser(req,env);return response({gateways:await all(db,"SELECT g.id,g.display_name,g.health_state,g.accept_pool_jobs,g.app_version,g.sms_permission_ready,g.inbox_read_ready,g.telephony_ready,g.network_ready,g.heartbeat_at,g.last_successful_3030_at,g.revoked_at,(SELECT avg((julianday(a.reply_received_at)-julianday(a.sms_sent_at))*86400.0) FROM dm_job_attempts a WHERE a.gateway_id=g.id AND a.sms_sent_at IS NOT NULL AND a.reply_received_at IS NOT NULL AND a.reply_received_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 days')) average_reply_seconds,COALESCE(q.quality_state,'HEALTHY') quality_state,COALESCE(q.consecutive_valid,0) consecutive_valid,q.suspended_until FROM dm_gateways g LEFT JOIN dm_gateway_quality_state q ON q.gateway_id=g.id WHERE g.owner_user_id=? ORDER BY g.created_at",me.id)},200,origin)}
  if(m==="POST"&&p==="/v1/client/gateways"){const me=await authUser(req,env),b=await readBody(req);if(!onlyKeys(b,["display_name"])||!validText(b.display_name,80))throw new ApiError(400,"display_name required");const gid=uid(),secret=token(),n=now();await run(db,"INSERT INTO dm_gateways(id,owner_user_id,display_name,credential_hash,accept_pool_jobs,created_at,updated_at) VALUES(?,?,?,?,1,?,?)",gid,me.id,b.display_name.trim(),await digest(secret),n,n);await run(db,"INSERT INTO dm_gateway_audit_events(actor_user_id,gateway_id,event_type,created_at) VALUES(?,?,?,?)",me.id,gid,"PERSONAL_GATEWAY_REGISTERED",n);return response({gateway_id:gid,gateway_token:secret},201,origin)}
  const pr=p.match(/^\/v1\/client\/gateways\/([0-9a-f-]+)\/pool-participation$/i);if(pr&&m==="PATCH"){const me=await authUser(req,env),b=await readBody(req);if(!onlyKeys(b,["accept_pool_jobs"])||typeof b.accept_pool_jobs!=="boolean")throw new ApiError(400,"accept_pool_jobs must be boolean");const x=await run(db,"UPDATE dm_gateways SET accept_pool_jobs=?,updated_at=? WHERE id=? AND owner_user_id=? AND revoked_at IS NULL",+b.accept_pool_jobs,now(),pr[1],me.id);if(!x.meta.changes)throw new ApiError(404,"Gateway not found");await run(db,"INSERT INTO dm_gateway_audit_events(actor_user_id,gateway_id,event_type,details,created_at) VALUES(?,?,?,?,?)",me.id,pr[1],b.accept_pool_jobs?"POOL_OPT_IN":"POOL_OPT_OUT",JSON.stringify({accept_pool_jobs:b.accept_pool_jobs}),now());await rebalance(db);return response({gateway_id:pr[1],accept_pool_jobs:b.accept_pool_jobs},200,origin)}
  const gd=p.match(/^\/v1\/client\/gateways\/([0-9a-f-]+)$/i);if(gd&&m==="DELETE"){const me=await authUser(req,env),x=await run(db,"UPDATE dm_gateways SET revoked_at=?,health_state='OFFLINE',accept_pool_jobs=0,updated_at=? WHERE id=? AND owner_user_id=? AND revoked_at IS NULL",now(),now(),gd[1],me.id);if(!x.meta.changes)throw new ApiError(404,"Gateway not found");await run(db,"INSERT INTO dm_gateway_audit_events(actor_user_id,gateway_id,event_type,created_at) VALUES(?,?,?,?)",me.id,gd[1],"PERSONAL_GATEWAY_REVOKED",now());await rebalance(db);return response({gateway_id:gd[1],revoked:true},200,origin)}
  if(m==="POST"&&p==="/v1/gateway/heartbeat"){
   const g=await authGateway(req,env),b=await readBody(req);
   const legacyReadinessFields=["sms_permission_ready","inbox_read_ready","telephony_ready","network_ready","worker_service_running","outbound_sms_enabled","selected_sim_ready"];
   if(!onlyKeys(b,["app_version","last_successful_3030_at",...legacyReadinessFields])||(b.app_version!=null&&!validText(b.app_version,40,0))||(b.last_successful_3030_at!=null&&!validText(b.last_successful_3030_at,64,0))||legacyReadinessFields.some(k=>b[k]!=null&&typeof b[k]!=="boolean"))throw new ApiError(400,"Heartbeat accepts presence metadata; legacy readiness fields are ignored");
   const legacyReadinessIgnored=legacyReadinessFields.some(k=>Object.prototype.hasOwnProperty.call(b,k));
   const n=now();
   await run(db,"UPDATE dm_gateways SET app_version=COALESCE(?,app_version),heartbeat_at=?,updated_at=? WHERE id=?",b.app_version||null,n,n,g.id);
   return response({gateway_id:g.id,health_state:"ONLINE",presence:"ONLINE",legacy_readiness_ignored:legacyReadinessIgnored,server_time:n,presence_expires_at:new Date(Date.parse(n)+60000).toISOString()},200,origin);
  }
  if(m==="GET"&&p==="/v1/gateway/readiness-challenges"){
   const g=await authGateway(req,env),n=now(),expires=new Date(Date.now()+15000).toISOString();
   const candidates=await all(db,"SELECT DISTINCT b.id batch_id FROM dm_check_batches b JOIN dm_check_jobs j ON j.batch_id=b.id WHERE b.cancellation_requested_at IS NULL AND j.state IN('QUEUED','RETRY_PENDING') AND (j.preferred_gateway_id=? OR j.preferred_gateway_id IS NULL OR EXISTS(SELECT 1 FROM dm_gateways pool WHERE pool.id=? AND pool.accept_pool_jobs=1) OR EXISTS(SELECT 1 FROM dm_gateways own WHERE own.id=? AND own.owner_user_id=b.requested_by_user_id)) ORDER BY b.created_at LIMIT 10",g.id,g.id,g.id);
   for(const candidate of candidates){
    await run(db,"INSERT INTO dm_gateway_readiness_challenges(id,batch_id,gateway_id,state,issued_at,expires_at) SELECT ?,?,?, 'PENDING',?,? WHERE NOT EXISTS(SELECT 1 FROM dm_gateway_readiness_challenges WHERE batch_id=? AND gateway_id=? AND issued_at>strftime('%Y-%m-%dT%H:%M:%fZ','now','-15 seconds'))",uid(),candidate.batch_id,g.id,n,expires,candidate.batch_id,g.id);
   }
   const challenges=await all(db,"SELECT id challenge_id,batch_id,issued_at,expires_at FROM dm_gateway_readiness_challenges WHERE gateway_id=? AND state='PENDING' AND expires_at>? ORDER BY issued_at LIMIT 10",g.id,n);
   return response({gateway_id:g.id,server_time:n,challenges},200,origin);
  }
  const readinessResponse=p.match(/^\/v1\/gateway\/readiness-challenges\/([0-9a-f-]+)\/response$/i);
  if(readinessResponse&&m==="POST"){
   const g=await authGateway(req,env),b=await readBody(req),challengeId=readinessResponse[1];
   const fields=["sms_permission_ready","inbox_read_ready","telephony_ready","network_ready","worker_service_running","outbound_sms_enabled","selected_sim_ready"];
   if(!onlyKeys(b,fields)||fields.some(k=>typeof b[k]!=="boolean"))throw new ApiError(400,"A complete live readiness snapshot is required");
   const n=now(),challenge=await first(db,"SELECT id,batch_id,state,expires_at FROM dm_gateway_readiness_challenges WHERE id=? AND gateway_id=?",challengeId,g.id);
   if(!challenge)throw new ApiError(404,"Readiness challenge not found for this Gateway");
   if(challenge.state!=="PENDING"||Date.parse(challenge.expires_at)<=Date.now())throw new ApiError(409,"Readiness challenge expired or already answered");
   const ready=fields.every(k=>b[k]===true);
   const changed=await run(db,"UPDATE dm_gateway_readiness_challenges SET state=?,sms_permission_ready=?,inbox_read_ready=?,telephony_ready=?,network_ready=?,worker_service_running=?,outbound_sms_enabled=?,selected_sim_ready=?,responded_at=? WHERE id=? AND gateway_id=? AND state='PENDING' AND expires_at>?",ready?"READY":"NOT_READY",+b.sms_permission_ready,+b.inbox_read_ready,+b.telephony_ready,+b.network_ready,+b.worker_service_running,+b.outbound_sms_enabled,+b.selected_sim_ready,n,challengeId,g.id,n);
   if(!changed.meta.changes)throw new ApiError(409,"Readiness challenge expired or was answered concurrently");
   return response({challenge_id:challengeId,batch_id:challenge.batch_id,readiness:ready?"READY":"NOT_READY",responded_at:n},200,origin);
  }
  if(m==="GET"&&p==="/v1/gateway/active-attempt"){const g=await authGateway(req,env),a=await first(db,"SELECT a.job_id,a.id attempt_id,a.state,a.lease_expires_at,j.canonical_device_id,j.query_profile,(b.cancellation_requested_at IS NOT NULL) batch_cancellation_requested,c.outcome cancellation_outcome,c.cooldown_until cancellation_cooldown_until FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id JOIN dm_check_batches b ON b.id=j.batch_id LEFT JOIN dm_gateway_attempt_cancellations c ON c.attempt_id=a.id WHERE a.gateway_id=? AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') LIMIT 1",g.id);return response({active_attempt:a||null,note:"Lease tokens are never recoverable from the server; retain them securely on the Gateway."},200,origin)}
  if(m==="GET"&&p==="/v1/gateway/queue"){
   const g=await authGateway(req,env);
   const active=await first(db,"SELECT a.job_id,a.id attempt_id,a.state,a.lease_expires_at,j.canonical_device_id,j.query_profile,a.attempt_number FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE a.gateway_id=? AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') LIMIT 1",g.id);
   const waiting=await all(db,"SELECT j.id job_id,j.canonical_device_id,j.query_profile,j.state,j.attempt_count,j.enqueued_at,j.preferred_gateway_id,b.created_at FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.state IN('QUEUED','RETRY_PENDING') AND b.cancellation_requested_at IS NULL AND 1=1 AND EXISTS(SELECT 1 FROM dm_tenant_device_access da WHERE da.tenant_id=j.tenant_id AND da.canonical_device_id=j.canonical_device_id AND da.access_state='ACTIVE') AND NOT EXISTS(SELECT 1 FROM dm_batch_gateway_exclusions ex WHERE ex.batch_id=j.batch_id AND ex.gateway_id=?) ORDER BY b.created_at,j.enqueued_at LIMIT 25",g.id);
   const dispatch=await dispatchSnapshot(db);
   return response({gateway_id:g.id,active_attempt:active||null,waiting_jobs:waiting,waiting_count:waiting.length,dispatch_state:dispatch,worker_health:g.health_state,heartbeat_at:g.heartbeat_at,note:"Only this Gateway's current attempt and globally eligible jobs are shown. Owner jobs are prioritised. Lease tokens are never exposed."},200,origin);
  }
  // Claim failures are tagged by stage so D1/runtime faults can be isolated from phone readiness.
  // Production release: v363 claim-stage diagnostics integrated on 2026-11-25.
  if(m==="POST"&&p==="/v1/gateway/jobs/claim"){
   const g=await authGateway(req,env);
   let stage="claim_start";
   try{
    const j=await claim(db,g.id,s=>{stage=s});
    stage="dispatch_snapshot";
    const dispatch=await dispatchSnapshot(db);
    return response({job:j,dispatch_state:dispatch},200,origin);
   }catch(error){
    console.error("Gateway claim endpoint failed",{stage,gateway_id:g.id,error:error instanceof Error?{name:error.name,message:error.message,stack:error.stack}:String(error)});
    return response({detail:"Internal controller error",diagnostic_stage:stage},500,origin);
   }
  }
  const jr=p.match(/^\/v1\/gateway\/jobs\/([0-9a-f-]+)\/(sending|awaiting-reply|result|cancel|ambiguous|send-failed)$/i);
  if(jr){const g=await authGateway(req,env),b=await readBody(req),jid=jr[1],action=jr[2];if(!validId(b.attempt_id))throw new ApiError(400,"attempt_id required");const allowed=action==="ambiguous"?["attempt_id","reason"]:action==="sending"?["attempt_id","lease_token"]:action==="awaiting-reply"?["attempt_id","lease_token","sms_sent_at"]:action==="result"?["attempt_id","lease_token","business_date","checked_at","received_at","values","parser_version"]:action==="cancel"?["attempt_id","lease_token","reason"]:["attempt_id","lease_token","failure_code"];if(!onlyKeys(b,allowed))throw new ApiError(400,"Unexpected field in Gateway request");const th=validText(b.lease_token,128,32)?await digest(b.lease_token):"";if(action!=="ambiguous"&&!th)throw new ApiError(400,"lease_token required");const a=await first(db,"SELECT a.*,j.state job_state,j.batch_id,j.tenant_id,j.query_profile,j.active_attempt_id active_attempt_id FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE a.id=? AND j.id=? AND a.gateway_id=? AND (?='' OR a.lease_token_hash=?)",b.attempt_id,jid,g.id,th,th);if(!a)throw new ApiError(409,"Attempt or lease is no longer valid");const n=now();
   if(action==="sending"){if(a.state==="SENDING"&&a.job_state==="SENDING"&&a.send_started_at)return response({job_id:jid,state:"SENDING"},200,origin);const x=await db.batch([db.prepare("UPDATE dm_job_attempts SET state='SENDING',send_started_at=? WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state='LEASED' AND send_started_at IS NULL AND lease_expires_at>? AND EXISTS(SELECT 1 FROM dm_check_jobs j JOIN dm_check_batches b ON b.id=j.batch_id WHERE j.id=dm_job_attempts.job_id AND b.cancellation_requested_at IS NULL)").bind(n,b.attempt_id,g.id,th,n),db.prepare("UPDATE dm_check_jobs SET state='SENDING',updated_at=? WHERE id=? AND active_attempt_id=? AND state='LEASED' AND EXISTS(SELECT 1 FROM dm_check_batches b WHERE b.id=dm_check_jobs.batch_id AND b.cancellation_requested_at IS NULL) AND EXISTS(SELECT 1 FROM dm_job_attempts WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state='SENDING')").bind(n,jid,b.attempt_id,b.attempt_id,g.id,th)]);if(!x[0].meta.changes||!x[1].meta.changes)throw new ApiError(409,"Attempt transition rejected");return response({job_id:jid,state:"SENDING"},200,origin)}
   if(action==="awaiting-reply"){if(a.state==="AWAITING_REPLY"&&a.job_state==="AWAITING_REPLY"&&a.sms_sent_at&&new Date(a.sms_sent_at).getTime()===new Date(b.sms_sent_at).getTime())return response({job_id:jid,state:"AWAITING_REPLY",reply_timeout_seconds:replyTimeoutSeconds(a.query_profile)},200,origin);if(a.state!=="SENDING"||a.job_state!=="SENDING"||!validText(b.sms_sent_at,64))throw new ApiError(409,"Job is not SENDING");const sent=new Date(b.sms_sent_at);if(isNaN(sent.getTime())||sent.getTime()>Date.now()+60000)throw new ApiError(400,"Invalid sms_sent_at");const timeout=replyTimeoutSeconds(a.query_profile),deadline=new Date(sent.getTime()+timeout*1000).toISOString();const x=await db.batch([db.prepare("UPDATE dm_job_attempts SET state='AWAITING_REPLY',sms_sent_at=?,reply_deadline_at=?,lease_expires_at=? WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state='SENDING' AND send_started_at IS NOT NULL").bind(sent.toISOString(),deadline,deadline,b.attempt_id,g.id,th),db.prepare("UPDATE dm_check_jobs SET state='AWAITING_REPLY',updated_at=? WHERE id=? AND active_attempt_id=? AND state='SENDING' AND EXISTS(SELECT 1 FROM dm_job_attempts WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state='AWAITING_REPLY')").bind(n,jid,b.attempt_id,b.attempt_id,g.id,th)]);if(!x[0].meta.changes||!x[1].meta.changes)throw new ApiError(409,"Attempt transition rejected");return response({job_id:jid,state:"AWAITING_REPLY",reply_timeout_seconds:timeout},200,origin)}
   if(action==="result"){
    if(a.state==="COMPLETED"&&await first(db,"SELECT id FROM dm_daily_sms_results WHERE attempt_id=?",b.attempt_id))return response({job_id:jid,state:"COMPLETED",cache_updated:false,replayed:true},200,origin);
    const lateReplyRecovery=mayAcceptLateReplyAfterDisconnect({
     attemptState:a.state,jobState:a.job_state,failureCode:a.failure_code,
     activeAttemptId:a.active_attempt_id,attemptId:b.attempt_id,
     sendStartedAt:a.send_started_at,smsSentAt:a.sms_sent_at,replyDeadlineAt:a.reply_deadline_at,receivedAt:b.received_at
    });
    if(!validText(b.business_date,10)||!/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(b.business_date)||Number.isNaN(Date.parse(b.business_date+"T00:00:00Z"))||new Date(b.business_date+"T00:00:00Z").toISOString().slice(0,10)!==b.business_date||!validText(b.checked_at,64)||!validText(b.received_at,64)||!validText(b.parser_version,40)||!b.values||typeof b.values!=="object"||!onlyKeys(b.values,["status","rawMessage","todayCount","mtdCount","todaySimRegCount","mtdSimRegCount","active","bar48","bar96","duplicates","monthlyTarget","reportDateTime"])||(!["LEASED","SENDING","AWAITING_REPLY"].includes(a.state)&&!lateReplyRecovery)||(!["LEASED","SENDING","AWAITING_REPLY"].includes(a.job_state)&&!lateReplyRecovery))throw new ApiError(409,"Result does not match live attempt");
    if(b.values.status!=null&&!["SUCCESS","NOT_FOUND"].includes(b.values.status))throw new ApiError(400,"Invalid Full-app SMS result status");
    for(const k of ["todayCount","mtdCount","todaySimRegCount","mtdSimRegCount","active","bar48","bar96","duplicates","monthlyTarget"])if(b.values[k]!=null&&(typeof b.values[k]!=="number"||!Number.isFinite(b.values[k])||b.values[k]<0))throw new ApiError(400,"Result metrics must be finite non-negative numbers");
    if(b.values.rawMessage!=null&&!validText(b.values.rawMessage,4096,1))throw new ApiError(400,"Invalid raw SMS message");
    if(b.values.reportDateTime!=null&&!validText(b.values.reportDateTime,120,0))throw new ApiError(400,"Invalid reportDateTime");
    if(isNaN(new Date(b.checked_at).getTime())||isNaN(new Date(b.received_at).getTime()))throw new ApiError(400,"Invalid result timestamps");
    if(!isUsefulGatewayResult(b.values)){
     await recordGatewayQuality(db,g.id,a.tenant_id,jid,b.attempt_id,"INVALID","Parsed reply contained no usable numeric metrics",qualityPolicyFromEnv(env));
     const cancelled=await first(db,"SELECT attempt_id FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome='CANCELLED_AFTER_SEND'",b.attempt_id);
     const alternatives=cancelled?{n:0}:await first(db,"SELECT count(*) n FROM dm_gateways g WHERE g.revoked_at IS NULL AND g.health_state='READY' AND g.sms_permission_ready=1 AND g.inbox_read_ready=1 AND g.telephony_ready=1 AND g.network_ready=1 AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND 1=1 AND NOT EXISTS(SELECT 1 FROM dm_gateway_quality_state q WHERE q.gateway_id=g.id AND q.quality_state='SUSPENDED' AND (q.suspended_until IS NULL OR q.suspended_until>strftime('%Y-%m-%dT%H:%M:%fZ','now'))) AND NOT EXISTS(SELECT 1 FROM dm_batch_gateway_exclusions ex WHERE ex.batch_id=? AND ex.gateway_id=g.id) AND g.id<>? AND NOT EXISTS(SELECT 1 FROM dm_job_attempts old WHERE old.job_id=? AND old.gateway_id=g.id AND old.failure_code='UNUSABLE_RESULT')",a.batch_id,g.id,jid);
     const nextState=cancelled?"CANCELLED":(alternatives?.n||0)>0?"RETRY_PENDING":"FAILED";
     await db.batch([
      db.prepare("UPDATE dm_job_attempts SET state='REJECTED',failure_code='UNUSABLE_RESULT',completed_at=? WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')").bind(n,b.attempt_id,g.id,th),
      db.prepare("UPDATE dm_check_jobs SET state=?,last_failed_gateway_id=CASE WHEN ?='RETRY_PENDING' THEN ? ELSE last_failed_gateway_id END,preferred_gateway_id=CASE WHEN ?='RETRY_PENDING' THEN NULL ELSE preferred_gateway_id END,active_attempt_id=NULL,updated_at=? WHERE id=? AND active_attempt_id=? AND state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')").bind(nextState,nextState,g.id,nextState,n,jid,b.attempt_id),
      db.prepare("UPDATE dm_check_batches SET assigned_gateway_id=NULL,assignment_updated_at=?,updated_at=? WHERE id=? AND NOT EXISTS(SELECT 1 FROM dm_check_jobs j WHERE j.batch_id=? AND j.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS'))").bind(n,n,a.batch_id,a.batch_id)
     ]);
     await refreshBatch(db,a.batch_id);if(nextState==="RETRY_PENDING")await rebalance(db);await advanceRequesterTurn(db);
     const quality=await first(db,"SELECT quality_state,suspended_until FROM dm_gateway_quality_state WHERE gateway_id=?",g.id);
     return response({job_id:jid,state:nextState,result_usable:false,excluded_gateway_id:g.id,gateway_quality:quality?.quality_state||"SUSPECT",note:cancelled?"The cancelled operation stopped; the reply was not useful and was not cached.":nextState==="FAILED"?"No other eligible Gateway remains for a fresh attempt; the device is marked failed for this operation.":"The reply was not useful; this device has been queued for a fresh attempt on another eligible Gateway."},202,origin);
    }
    await recordGatewayQuality(db,g.id,a.tenant_id,jid,b.attempt_id,"VALID",null,qualityPolicyFromEnv(env));
    const x=await db.batch([
     db.prepare("INSERT INTO dm_daily_sms_results(id,tenant_id,canonical_device_id,business_date,checked_at,received_at,values_json,gateway_id,job_id,attempt_id,parser_version,created_at) SELECT ?,j.tenant_id,j.canonical_device_id,?,?,?,?,?,?,?,?,? FROM dm_check_jobs j JOIN dm_job_attempts a ON a.job_id=j.id WHERE j.id=? AND a.id=? AND a.gateway_id=? AND a.lease_token_hash=? AND a.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') AND j.state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS') ON CONFLICT(tenant_id,canonical_device_id,business_date) DO UPDATE SET checked_at=excluded.checked_at,received_at=excluded.received_at,values_json=excluded.values_json,gateway_id=excluded.gateway_id,job_id=excluded.job_id,attempt_id=excluded.attempt_id,parser_version=excluded.parser_version WHERE excluded.checked_at>dm_daily_sms_results.checked_at").bind(uid(),b.business_date,new Date(b.checked_at).toISOString(),new Date(b.received_at).toISOString(),JSON.stringify(b.values),g.id,jid,b.attempt_id,b.parser_version,n,jid,b.attempt_id,g.id,th),
     db.prepare("UPDATE dm_job_attempts SET state='COMPLETED',reply_received_at=?,completed_at=? WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')").bind(new Date(b.received_at).toISOString(),n,b.attempt_id,g.id,th),
     db.prepare("UPDATE dm_check_jobs SET state=CASE WHEN EXISTS(SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome='CANCELLED_AFTER_SEND') THEN 'CANCELLED' ELSE 'COMPLETED' END,updated_at=? WHERE id=? AND active_attempt_id=? AND state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')").bind(b.attempt_id,n,jid,b.attempt_id)
    ]);
    if(!x[1].meta.changes||!x[2].meta.changes)throw new ApiError(409,"Result does not match live attempt");
    if(lateReplyRecovery){
     const released=await run(db,"UPDATE dm_gateways SET health_state=CASE WHEN revoked_at IS NOT NULL OR heartbeat_at IS NULL OR heartbeat_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') THEN 'OFFLINE' WHEN sms_permission_ready=1 AND inbox_read_ready=1 AND telephony_ready=1 AND network_ready=1 THEN 'READY' ELSE 'NOT_READY' END,quarantined_reason=NULL,updated_at=? WHERE id=? AND health_state='QUARANTINED' AND quarantined_reason='SMS send/reply outcome is uncertain; inbox correlation requires review'",n,g.id);
     if(released.meta.changes){
      await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at,app_version) SELECT id,'QUARANTINED',health_state,?,app_version FROM dm_gateways WHERE id=?",n,g.id);
      await run(db,"INSERT INTO dm_gateway_audit_events(tenant_id,gateway_id,job_id,event_type,details,created_at) VALUES(?,?,?,?,?,?)",a.tenant_id,g.id,jid,"GATEWAY_LATE_REPLY_RECOVERED",JSON.stringify({attempt_id:b.attempt_id,reply_received_at:b.received_at,reply_deadline_at:a.reply_deadline_at}),n);
     }
    }
    await refreshBatch(db,a.batch_id);await advanceRequesterTurn(db);
    return response({job_id:jid,state:"COMPLETED",cache_updated:x[0].meta.changes>0,replayed:false},200,origin);
   }
   if(action==="cancel"){
    if(b.reason!=null&&!validText(b.reason,240,0))throw new ApiError(400,"Invalid cancellation reason");
    const reason=b.reason==null||!b.reason.trim()?null:b.reason.trim();
    await db.batch([
     db.prepare("INSERT OR IGNORE INTO dm_gateway_attempt_cancellations(attempt_id,job_id,gateway_id,outcome,reason,cooldown_until,created_at) SELECT a.id,a.job_id,a.gateway_id,CASE WHEN a.state='LEASED' AND j.state='LEASED' AND a.send_started_at IS NULL AND a.sms_sent_at IS NULL THEN 'CANCELLED_BEFORE_SEND' WHEN a.state='AWAITING_REPLY' AND j.state='AWAITING_REPLY' AND a.send_started_at IS NOT NULL AND a.sms_sent_at IS NOT NULL THEN 'CANCELLED_AFTER_SEND' WHEN a.state IN('SENDING','AMBIGUOUS') OR j.state IN('SENDING','AMBIGUOUS') THEN 'BLOCKED_QUARANTINED' END,?,NULL,? FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE a.id=? AND a.job_id=? AND a.gateway_id=? AND a.lease_token_hash=? AND j.active_attempt_id=a.id AND ((a.state='LEASED' AND j.state='LEASED' AND a.send_started_at IS NULL AND a.sms_sent_at IS NULL) OR (a.state='AWAITING_REPLY' AND j.state='AWAITING_REPLY' AND a.send_started_at IS NOT NULL AND a.sms_sent_at IS NOT NULL) OR a.state IN('SENDING','AMBIGUOUS') OR j.state IN('SENDING','AMBIGUOUS'))").bind(reason,n,b.attempt_id,jid,g.id,th),
     db.prepare("UPDATE dm_job_attempts SET state='REJECTED',completed_at=?,failure_code='USER_CANCELLED_BEFORE_SEND' WHERE id=? AND state='LEASED' AND EXISTS(SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome='CANCELLED_BEFORE_SEND')").bind(n,b.attempt_id,b.attempt_id),
     db.prepare("UPDATE dm_check_jobs SET state='CANCELLED',active_attempt_id=NULL,updated_at=? WHERE id=? AND active_attempt_id=? AND state='LEASED' AND EXISTS(SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome='CANCELLED_BEFORE_SEND')").bind(n,jid,b.attempt_id,b.attempt_id),
     db.prepare("UPDATE dm_gateways SET health_state='QUARANTINED',quarantined_reason='Cancellation requested while SMS submission/result is uncertain',accept_pool_jobs=0,updated_at=? WHERE id=? AND EXISTS(SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND outcome='BLOCKED_QUARANTINED')").bind(n,g.id,b.attempt_id),
     db.prepare("INSERT INTO dm_gateway_audit_events(tenant_id,gateway_id,job_id,event_type,details,created_at) SELECT j.tenant_id,c.gateway_id,c.job_id,CASE c.outcome WHEN 'CANCELLED_BEFORE_SEND' THEN 'GATEWAY_ATTEMPT_CANCELLED_BEFORE_SEND' WHEN 'CANCELLED_AFTER_SEND' THEN 'GATEWAY_CANCEL_REQUESTED_IN_FLIGHT' ELSE 'GATEWAY_CANCELLATION_BLOCKED_UNCERTAIN_SEND' END,?,? FROM dm_gateway_attempt_cancellations c JOIN dm_check_jobs j ON j.id=c.job_id WHERE c.attempt_id=? AND c.created_at=?").bind(JSON.stringify({attempt_id:b.attempt_id,reason}),n,b.attempt_id,n)
    ]);
    const cancellation=await first(db,"SELECT outcome,cooldown_until FROM dm_gateway_attempt_cancellations WHERE attempt_id=? AND gateway_id=? AND job_id=?",b.attempt_id,g.id,jid);
    if(!cancellation)throw new ApiError(409,"Cancellation did not match the active attempt");
    let cooldownUntil:string|null=cancellation.cooldown_until||null;
    if(cancellation.outcome==="CANCELLED_AFTER_SEND"){
     if(!cooldownUntil){cooldownUntil=new Date(Date.now()+CANCELLATION_SAFETY_COOLDOWN_MS).toISOString();await run(db,"UPDATE dm_gateway_attempt_cancellations SET cooldown_until=? WHERE attempt_id=? AND gateway_id=? AND job_id=?",cooldownUntil,b.attempt_id,g.id,jid);}
     await extendGlobalDispatchCooldown(db,cooldownUntil);
    }
    if(cancellation.outcome==="BLOCKED_QUARANTINED"&&g.health_state!=="QUARANTINED")await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at) VALUES(?,?,?,?)",g.id,g.health_state,"QUARANTINED",n);
    if(cancellation.outcome==="CANCELLED_BEFORE_SEND")await refreshBatch(db,a.batch_id);
    const inFlight=cancellation.outcome==="CANCELLED_AFTER_SEND";
    const cooldownSeconds=cooldownUntil?Math.max(0,Math.ceil((Date.parse(cooldownUntil)-Date.now())/1000)):0;
    return response({job_id:jid,attempt_id:b.attempt_id,outcome:inFlight?"CANCEL_REQUESTED_IN_FLIGHT":cancellation.outcome,reply_deadline_at:inFlight?a.reply_deadline_at:null,cooldown_until:cooldownUntil,cooldown_seconds:cooldownSeconds,inter_user_quiet_period_applies:true,note:inFlight?"The SMS already sent cannot be recalled. Its original reply window remains active. A shared four-minute cancellation safety cooldown applies from this cancellation; after the requester turn resolves, the server also enforces the inter-user quiet policy.":null},200,origin);
   }
   if(action==="ambiguous"){if(!validText(b.reason,160))throw new ApiError(400,"reason required");const quarantineStartedAt=n,quarantineExpiresAt=gatewayQuarantineExpiry(quarantineStartedAt,gatewayQuarantineWindowMs(env.GATEWAY_QUARANTINE_WINDOW_MINUTES));await db.batch([db.prepare("UPDATE dm_job_attempts SET state='AMBIGUOUS',failure_code=?,quarantine_started_at=COALESCE(quarantine_started_at,?),quarantine_expires_at=COALESCE(quarantine_expires_at,?) WHERE id=? AND state IN('LEASED','SENDING','AWAITING_REPLY')").bind(b.reason,quarantineStartedAt,quarantineExpiresAt,b.attempt_id),db.prepare("UPDATE dm_check_jobs SET state='AMBIGUOUS',failure_code=?,quarantine_started_at=COALESCE(quarantine_started_at,?),quarantine_expires_at=COALESCE(quarantine_expires_at,?),updated_at=? WHERE id=? AND active_attempt_id=?").bind(b.reason,quarantineStartedAt,quarantineExpiresAt,n,jid,b.attempt_id),db.prepare("UPDATE dm_gateways SET health_state='QUARANTINED',quarantined_reason=?,accept_pool_jobs=0,updated_at=? WHERE id=?").bind(b.reason,n,g.id)]);if(g.health_state!=="QUARANTINED")await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at) VALUES(?,?,?,?)",g.id,g.health_state,"QUARANTINED",n);await run(db,"INSERT INTO dm_gateway_audit_events(tenant_id,gateway_id,job_id,event_type,details,created_at) VALUES(?,?,?,?,?,?)",a.tenant_id,g.id,jid,"GATEWAY_ATTEMPT_AMBIGUOUS",JSON.stringify({attempt_id:b.attempt_id,reason:b.reason}),n);await refreshBatch(db,a.batch_id);return response({job_id:jid,state:"AMBIGUOUS",gateway_health:"QUARANTINED",quarantine_started_at:quarantineStartedAt,quarantine_expires_at:quarantineExpiresAt},200,origin)}
   if(action==="send-failed"){if(!validText(b.failure_code,100)||a.state!=="LEASED"||a.job_state!=="LEASED"||a.send_started_at||a.sms_sent_at)throw new ApiError(409,"Not a definitive pre-transmission send failure");const next=a.attempt_number>=2?"FAILED":"RETRY_PENDING";await db.batch([db.prepare("UPDATE dm_job_attempts SET state='SEND_FAILED',failure_code=?,completed_at=? WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state='LEASED' AND send_started_at IS NULL").bind(b.failure_code,n,b.attempt_id,g.id,th),db.prepare("UPDATE dm_check_jobs SET state=?,active_attempt_id=NULL,updated_at=? WHERE id=? AND active_attempt_id=? AND state='LEASED' AND EXISTS(SELECT 1 FROM dm_job_attempts WHERE id=? AND gateway_id=? AND lease_token_hash=? AND state='SEND_FAILED')").bind(next,n,jid,b.attempt_id,b.attempt_id,g.id,th)]);await refreshBatch(db,a.batch_id);await rebalance(db);return response({job_id:jid,state:next},200,origin)}
  }
  const resolveAttempt=p.match(/^\/v1\/operator\/attempts\/([0-9a-f-]+)\/resolve$/i);
  if(resolveAttempt&&m==="POST"){
   const me=await authUser(req,env),b=await readBody(req),aid=resolveAttempt[1];
   const operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);
   if(!operator||!operator.active)throw new ApiError(403,"Controller operator role required");
   if(!onlyKeys(b,["resolution","resolution_note"]))throw new ApiError(400,"Unexpected operator resolution field");
   if(!["DISCARD_NO_RETRY","REQUEUE_AFTER_INBOX_CLEARED"].includes(b.resolution)||!validText(b.resolution_note,500,12))throw new ApiError(400,"A supported resolution and meaningful 12–500 character note are required");
   const a=await first(db,"SELECT a.id,a.job_id,a.gateway_id,a.state,j.state job_state,j.batch_id,j.tenant_id,j.attempt_count,j.max_attempts FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE a.id=?",aid);
   if(!a||a.state!=="AMBIGUOUS"||a.job_state!=="AMBIGUOUS")throw new ApiError(409,"Ambiguous attempt is no longer awaiting operator resolution");
   const n=now(),next=b.resolution==="REQUEUE_AFTER_INBOX_CLEARED"&&a.attempt_count<a.max_attempts?"RETRY_PENDING":"FAILED";
   await db.batch([
    db.prepare("UPDATE dm_job_attempts SET state='TIMED_OUT',failure_code=?,completed_at=? WHERE id=? AND state='AMBIGUOUS'").bind(b.resolution,n,aid),
    db.prepare("UPDATE dm_check_jobs SET state=?,updated_at=? WHERE id=? AND state='AMBIGUOUS'").bind(next,n,a.job_id),
    db.prepare("INSERT INTO dm_gateway_audit_events(tenant_id,actor_user_id,gateway_id,job_id,event_type,details,created_at) VALUES(?,?,?,?,?,?,?)").bind(a.tenant_id,me.id,a.gateway_id,a.job_id,"AMBIGUOUS_ATTEMPT_RESOLVED",JSON.stringify({resolution:b.resolution,note:b.resolution_note}),n)
   ]);
   await refreshBatch(db,a.batch_id);if(next==="RETRY_PENDING")await rebalance(db);
   return response({attempt_id:aid,job_id:a.job_id,resolution:b.resolution,job_state:next,gateway_remains_quarantined:true},200,origin);
  }
  const releaseGateway=p.match(/^\/v1\/operator\/gateways\/([0-9a-f-]+)\/release-quarantine$/i);
  if(releaseGateway&&m==="POST"){
   const me=await authUser(req,env),b=await readBody(req),gid=releaseGateway[1];
   const operator=await first(db,"SELECT active FROM dm_controller_operators WHERE user_id=?",me.id);
   if(!operator||!operator.active)throw new ApiError(403,"Controller operator role required");
   if(!onlyKeys(b,["resolution_note"]))throw new ApiError(400,"Unexpected operator release field");
   if(!validText(b.resolution_note,500,12))throw new ApiError(400,"A meaningful 12–500 character resolution note is required");
   const g=await first(db,"SELECT * FROM dm_gateways WHERE id=?",gid);if(!g||g.health_state!=="QUARANTINED")throw new ApiError(409,"Gateway is not quarantined");
   if(await first(db,"SELECT id FROM dm_job_attempts WHERE gateway_id=? AND state='AMBIGUOUS' LIMIT 1",gid))throw new ApiError(409,"Resolve every ambiguous attempt before releasing this Gateway");
   const state=g.revoked_at?"OFFLINE":(g.sms_permission_ready&&g.inbox_read_ready&&g.telephony_ready&&g.network_ready?"READY":"NOT_READY"),n=now();
   await db.batch([
    db.prepare("UPDATE dm_gateways SET health_state=?,quarantined_reason=NULL,updated_at=? WHERE id=? AND health_state='QUARANTINED'").bind(state,n,gid),
    db.prepare("INSERT INTO dm_gateway_audit_events(actor_user_id,gateway_id,event_type,details,created_at) VALUES(?,?,?,?,?)").bind(me.id,gid,"QUARANTINE_RELEASED",JSON.stringify({resolution_note:b.resolution_note}),n)
   ]);
   await run(db,"INSERT INTO dm_gateway_health_events(gateway_id,previous_state,new_state,event_at,app_version) VALUES(?,?,?,?,?)",gid,"QUARANTINED",state,n,g.app_version);await rebalance(db);return response({gateway_id:gid,health_state:state,released:true},200,origin);
  }
  const analytics=p.match(/^\/v1\/client\/tenants\/([0-9a-f-]+)\/gateway-analytics$/i);if(analytics&&m==="GET"){const me=await authUser(req,env),t=analytics[1],mem=await membership(db,t,me.id);if(!["OWNER","ADMIN"].includes(mem.role))throw new ApiError(403,"Tenant administrator access required");const metrics=await first(db,"SELECT (SELECT count(*) FROM dm_check_batches WHERE tenant_id=?) total_requests,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=?) total_devices_requested,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=? AND state='COMPLETED') completed_devices,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=? AND state='FAILED') failed_devices,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=? AND failure_code='EXPIRED_UNRESOLVED') expired_unresolved_devices,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=? AND state='CANCELLED') cancelled_devices,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=? AND state IN('QUEUED','RETRY_PENDING')) waiting_devices,(SELECT count(*) FROM dm_check_jobs WHERE tenant_id=? AND state IN('LEASED','SENDING','AWAITING_REPLY','AMBIGUOUS')) active_devices,(SELECT count(*) FROM dm_check_batches WHERE tenant_id=? AND cancellation_requested_at IS NOT NULL) cancelled_requests,(SELECT count(*) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.tenant_id=?) total_attempts,(SELECT count(*) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.tenant_id=? AND a.state='TIMED_OUT') timed_out_attempts,(SELECT count(*) FROM dm_job_attempts a JOIN dm_check_jobs j ON j.id=a.job_id WHERE j.tenant_id=? AND a.state='AMBIGUOUS') ambiguous_attempts,(SELECT count(*) FROM dm_gateways g WHERE g.owner_user_id IN(SELECT user_id FROM dm_tenant_memberships WHERE tenant_id=?)) registered_gateways,(SELECT count(*) FROM dm_gateways g WHERE g.owner_user_id IN(SELECT user_id FROM dm_tenant_memberships WHERE tenant_id=?) AND g.health_state='READY' AND g.revoked_at IS NULL AND g.heartbeat_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds') AND g.sms_permission_ready=1 AND g.inbox_read_ready=1 AND g.telephony_ready=1 AND g.network_ready=1) ready_gateways,(SELECT count(*) FROM dm_gateways g WHERE g.owner_user_id IN(SELECT user_id FROM dm_tenant_memberships WHERE tenant_id=?) AND g.health_state='QUARANTINED') quarantined_gateways,(SELECT count(*) FROM dm_gateways g WHERE g.owner_user_id IN(SELECT user_id FROM dm_tenant_memberships WHERE tenant_id=?) AND (g.revoked_at IS NOT NULL OR g.health_state='OFFLINE' OR g.heartbeat_at IS NULL OR g.heartbeat_at<strftime('%Y-%m-%dT%H:%M:%fZ','now','-60 seconds'))) offline_gateways",...Array(16).fill(t));if(!metrics)throw new ApiError(500,"Analytics query failed");const daily=await all(db,"SELECT substr(created_at,1,10) day,count(*) requests FROM dm_check_batches WHERE tenant_id=? AND created_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 days') GROUP BY substr(created_at,1,10) ORDER BY day",t),queue=await all(db,"SELECT snapshot_minute,pending_devices,waiting_devices,active_devices,ready_gateways,busy_gateways FROM dm_tenant_queue_snapshots WHERE tenant_id=? AND captured_at>=strftime('%Y-%m-%dT%H:%M:%fZ','now','-30 days') ORDER BY captured_at",t);const total=metrics.total_requests||0,done=metrics.completed_devices||0,failed=metrics.failed_devices||0,attempts=metrics.total_attempts||0;return response({period_days:30,metrics:{...metrics,request_cancellation_rate_percent:total?Math.round(metrics.cancelled_requests*1000/total)/10:0,device_success_rate_percent:done+failed?Math.round(done*1000/(done+failed))/10:null,attempt_timeout_rate_percent:attempts?Math.round(metrics.timed_out_attempts*1000/attempts)/10:null},daily_activity:daily,queue_depth_history_30d:queue,note:"Tenant-scoped metrics; queue snapshots are sampled by scheduled recovery."},200,origin)}
  return response({detail:"Endpoint not found"},404,origin);
 }catch(e){if(e instanceof ApiError)return response({detail:e.message},e.status,origin);console.error("Gateway controller error",e);return response({detail:"Internal controller error"},500,origin)}
}
export default {
 fetch(req:Request,env:Env){return handle(req,env)},
 async scheduled(event:ScheduledController,env:Env,ctx:ExecutionContext){
  // Every minute: bounded lease expiry and requester-turn safety.
  // Every five minutes: broad maintenance scans, batch rebalance and queue snapshots.
  const runMaintenance=new Date(event.scheduledTime*1000).getUTCMinutes()%5===0;
  const recovery=recover(env.DB,runMaintenance,gatewayQuarantineWindowMs(env.GATEWAY_QUARANTINE_WINDOW_MINUTES)).catch(e=>console.error("Scheduled recovery failed",e));
  if(event.cron==="17 0 * * *")ctx.waitUntil(Promise.all([recovery,pruneExpiredHistory(env.DB).catch(e=>console.error("Daily history cleanup failed",e))]));
  else ctx.waitUntil(recovery);
 }
};
