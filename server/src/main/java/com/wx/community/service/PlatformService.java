package com.wx.community.service;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.BusinessException;
import com.wx.community.data.MybatisDatabase;
import org.springframework.beans.factory.annotation.Value; import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import javax.crypto.Mac; import javax.crypto.spec.SecretKeySpec; import java.nio.charset.StandardCharsets;
import java.sql.Timestamp; import java.time.*; import java.time.temporal.ChronoUnit; import java.util.*;
import java.time.format.DateTimeFormatter;

@Service public class PlatformService {
 private final MybatisDatabase db; private final ObjectMapper json; private final ZoneId zone=ZoneId.of("Asia/Shanghai"); private final byte[] qrSecret;
 public PlatformService(MybatisDatabase db,ObjectMapper json,@Value("${app.qr-secret}")String qrSecret){this.db=db;this.json=json;this.qrSecret=qrSecret.getBytes(StandardCharsets.UTF_8);}
 public List<Map<String,Object>> activities(Long uid){String sql="select a.*,coalesce(a.cover_url,(select image_url from content_items where content_type='DEFAULT_ACTIVITY_IMAGE' and enabled=true order by id limit 1)) effective_cover_url,(select count(*) from activity_participations p2 where p2.activity_id=a.id and p2.status in ('REGISTERED','CHECKED_IN')) approved_registrations,case when a.participant_limit>0 then greatest(a.participant_limit-(select count(*) from activity_participations p3 where p3.activity_id=a.id and p3.status in ('REGISTERED','CHECKED_IN')),0) else null end remaining_slots,p.status participation_status,p.reject_reason from activities a left join activity_participations p on p.activity_id=a.id and p.user_id=#{} where a.end_time>=now() and (a.status='PUBLISHED' or p.id is not null) order by case when a.status='PUBLISHED' then 0 else 1 end,a.start_time desc";return db.queryForList(sql,uid==null?-1:uid);}
 public Map<String,Object> activityPage(Long uid,int page){int p=Math.max(1,page),size=5;String base=" from activities a left join activity_participations p on p.activity_id=a.id and p.user_id=#{} where a.end_time>=now() and (a.status='PUBLISHED' or p.id is not null)";long total=Optional.ofNullable(db.queryForObject("select count(*)"+base,Long.class,uid==null?-1:uid)).orElse(0L);List<Map<String,Object>> items=db.queryForList("select a.*,coalesce(a.cover_url,(select image_url from content_items where content_type='DEFAULT_ACTIVITY_IMAGE' and enabled=true order by id limit 1)) effective_cover_url,(select count(*) from activity_participations p2 where p2.activity_id=a.id and p2.status in ('REGISTERED','CHECKED_IN')) approved_registrations,case when a.participant_limit>0 then greatest(a.participant_limit-(select count(*) from activity_participations p3 where p3.activity_id=a.id and p3.status in ('REGISTERED','CHECKED_IN')),0) else null end remaining_slots,p.status participation_status,p.reject_reason"+base+" order by case when a.status='PUBLISHED' then 0 else 1 end,a.start_time desc,a.id desc limit #{} offset #{}",uid==null?-1:uid,size,(p-1)*size);Map<String,Object> out=new LinkedHashMap<>();out.put("items",items);out.put("total",total);out.put("page",p);out.put("pageSize",size);out.put("hasMore",p*size<total);return out;}
 public Map<String,Object> endedActivities(Long uid,int page){int p=Math.max(1,page),size=5;String base=" from activities a left join activity_participations p on p.activity_id=a.id and p.user_id=#{} where a.status='PUBLISHED' and a.end_time<now()";long total=Optional.ofNullable(db.queryForObject("select count(*)"+base,Long.class,uid==null?-1:uid)).orElse(0L);List<Map<String,Object>> items=db.queryForList("select a.*,coalesce(a.cover_url,(select image_url from content_items where content_type='DEFAULT_ACTIVITY_IMAGE' and enabled=true order by id limit 1)) effective_cover_url,p.status participation_status"+base+" order by a.end_time desc,a.id desc limit #{} offset #{}",uid==null?-1:uid,size,(p-1)*size);Map<String,Object> out=new LinkedHashMap<>();out.put("items",items);out.put("total",total);out.put("page",p);out.put("pageSize",size);out.put("hasMore",p*size<total);return out;}
 public Map<String,Object> activity(Long id,Long uid){return one("select a.*,coalesce(a.cover_url,(select image_url from content_items where content_type='DEFAULT_ACTIVITY_IMAGE' and enabled=true order by id limit 1)) effective_cover_url,(select count(*) from activity_participations p2 where p2.activity_id=a.id and p2.status in ('REGISTERED','CHECKED_IN')) approved_registrations,case when a.participant_limit>0 then greatest(a.participant_limit-(select count(*) from activity_participations p3 where p3.activity_id=a.id and p3.status in ('REGISTERED','CHECKED_IN')),0) else null end remaining_slots,p.status participation_status,p.checked_in_at,p.reject_reason from activities a left join activity_participations p on p.activity_id=a.id and p.user_id=#{} where a.id=#{}",uid==null?-1:uid,id);}
 public List<Map<String,Object>> products(){activateScheduledProducts();LocalDateTime now=LocalDateTime.now(zone);List<Map<String,Object>> rows=db.queryForList(productSelect()+" where p.status in ('ON_SALE','SCHEDULED') and (p.status='ON_SALE' or p.publish_at>now()) order by p.sort_order asc,p.id desc");List<Map<String,Object>> result=new ArrayList<>();for(Map<String,Object> row:rows)result.add(productView(row,now));return result;}
 public Map<String,Object> productPage(int page){activateScheduledProducts();int p=Math.max(1,page),size=10;LocalDateTime now=LocalDateTime.now(zone);String where=" where p.status in ('ON_SALE','SCHEDULED') and (p.status='ON_SALE' or p.publish_at>now())";long total=Optional.ofNullable(db.queryForObject("select count(*) from products p"+where,Long.class)).orElse(0L);List<Map<String,Object>> rows=db.queryForList(productSelect()+where+" order by p.sort_order asc,p.id desc limit #{} offset #{}",size,(p-1)*size);List<Map<String,Object>> items=new ArrayList<>();for(Map<String,Object> row:rows)items.add(productView(row,now));Map<String,Object> out=new LinkedHashMap<>();out.put("items",items);out.put("total",total);out.put("page",p);out.put("pageSize",size);out.put("hasMore",p*size<total);return out;}
 public Map<String,Object> product(Long id){activateScheduledProducts();LocalDateTime now=LocalDateTime.now(zone);return productView(one(productSelect()+" where p.id=#{} and p.status in ('ON_SALE','SCHEDULED') and (p.status='ON_SALE' or p.publish_at>now())",id),now);}
 private String productSelect(){return "select p.id,p.name,p.product_type,p.cover_url,p.description,p.points_cost,p.status,p.publish_mode,p.publish_at,p.per_user_limit,p.claim_period,p.sort_order,p.created_at,p.updated_at,case when p.product_type='PHYSICAL' then p.stock else (select count(*) from product_coupon_codes c where c.product_id=p.id and c.status='AVAILABLE') end available_stock,case when p.product_type='PHYSICAL' then p.stock else (select count(*) from product_coupon_codes c where c.product_id=p.id and c.status='AVAILABLE') end stock,case when p.product_type='PHYSICAL' then p.locked_stock else 0 end locked_stock,case when p.product_type='PHYSICAL' then p.redeemed_stock else (select count(*) from product_coupon_codes c where c.product_id=p.id and c.status='ASSIGNED') end redeemed_stock from products p";}
 private Map<String,Object> productView(Map<String,Object> source,LocalDateTime now){Map<String,Object> result=new LinkedHashMap<>(source);boolean prelaunch="SCHEDULED".equals(String.valueOf(source.get("status")))&&source.get("publish_at")!=null&&toDateTime(source.get("publish_at")).isAfter(now);result.put("is_prelaunch",prelaunch);result.put("server_time",now);return result;}
 public Map<String,Object> profile(Long uid){
  expireUser(uid);
  Map<String,Object> user=new LinkedHashMap<>(one("select id,nickname,avatar_url,phone,points,status,created_at,real_name,gender,birth_date,grade_year,graduation_school,major_direction,city,profile_rewarded from users where id=#{}",uid));
  user.put("age",ageFromBirthDate(user.get("birth_date")));
  user.put("profileComplete",profileComplete(user));
  user.put("profileRewarded",Boolean.TRUE.equals(asBoolean(user.get("profile_rewarded"))));
  return user;
 }
 @Transactional public Map<String,Object> updateProfileDetails(Long uid,Map<String,Object> details){
  Map<String,Object> current=one("select * from users where id=#{} for update",uid);
  String nickname=profileNicknamePreserve(details,"nickname",current.get("nickname"));
  String avatarUrl=profileTextPreserve(details,"avatarUrl",current.get("avatar_url"));
  String realName=profileText(details,"realName",current.get("real_name"));
  LocalDate birthDate=profileBirthDate(details,current.get("birth_date"));
  Integer gradeYear=profileGradeYear(details,current.get("grade_year"));
  String graduationSchool=profileText(details,"graduationSchool",current.get("graduation_school"));
  String majorDirection=profileText(details,"majorDirection",current.get("major_direction"));
  String city=profileText(details,"city",current.get("city"));
  String gender=profileText(details,"gender",current.get("gender"));
  String phone=profilePhone(details,current.get("phone"));
  db.update("update users set nickname=#{},avatar_url=#{},gender=#{},real_name=#{},birth_date=#{},grade_year=#{},graduation_school=#{},major_direction=#{},city=#{},phone=#{} where id=#{}",nickname,avatarUrl,gender,realName,birthDate,gradeYear,graduationSchool,majorDirection,city,phone,uid);
  boolean complete=profileComplete(realName,gender,birthDate,gradeYear,graduationSchool,majorDirection,city,phone);
  boolean rewarded=Boolean.TRUE.equals(asBoolean(current.get("profile_rewarded")));
  boolean rewardGranted=false;
  if(complete&&!rewarded){
   String rewardKey="profile:"+uid;
   boolean alreadyIssued=count("select count(*) from point_logs where idempotency_key=#{}",rewardKey)>0;
   int rewardPoints=rewardPoints("REWARD_PROFILE",100);
   if(!alreadyIssued)issueAward(uid,rewardPoints,"PROFILE","PROFILE",String.valueOf(uid),rewardKey,"完善个人资料获得"+rewardPoints+"积分",null);
   db.update("update users set profile_rewarded=true where id=#{}",uid);
   rewardGranted=!alreadyIssued;
  }
  Map<String,Object> result=new LinkedHashMap<>(profile(uid));
  result.put("rewardGranted",rewardGranted);
  return result;
 }
 public List<Map<String,Object>> pointLogs(Long uid){expireUser(uid);return db.queryForList("select * from point_logs where user_id=#{} order by created_at desc",uid);}
 public List<Map<String,Object>> orders(Long uid){expireOrders();return db.queryForList("select id,order_no,user_id,product_id,product_type,points,status,expire_at,created_at,product_name,product_cover_url,picked_at,canceled_at,cancel_reason from orders where user_id=#{} order by created_at desc",uid);}
 public Map<String,Object> couponForOrder(Long uid,Long orderId){Map<String,Object> row=one("select id,product_type,coupon_code_snapshot from orders where id=#{} and user_id=#{} and product_type in ('METRO_COUPON','BARCODE_COUPON','COFFEE_COUPON') and status='PICKED_UP'",orderId,uid);row.put("code",row.remove("coupon_code_snapshot"));return row;}
 public Map<String,Object> home(Long uid){Map<String,Object> m=new LinkedHashMap<>();m.put("banners",content("BANNER"));m.put("about",content("ABOUT"));m.put("activities",activities(uid).stream().limit(3).toList());if(uid!=null){Map<String,Object> user=profile(uid);m.put("points",user.get("points"));m.put("user",user);m.put("questionnaire",activeQuestionnaire(uid));}else m.put("points",0);return m;}
 public List<Map<String,Object>> content(String type){
  if("BANNER".equals(type))return activeBanners();
  return db.queryForList("select * from content_items where content_type=#{} and enabled=true order by sort_order,id",type);
 }
 public Map<String,Object> rewardConfig(){
  return Map.of("profileRewardPoints",rewardPoints("REWARD_PROFILE",100),"dailyCheckinPoints",rewardPoints("REWARD_DAILY_CHECKIN",10));
 }
 private int rewardPoints(String type,int fallback){
  List<Map<String,Object>> rows=db.queryForList("select content from content_items where content_type=#{} and enabled=true order by id limit 1",type);
  if(rows.isEmpty())return fallback;
  String value=String.valueOf(rows.get(0).getOrDefault("content","")).replaceAll("<[^>]+>","").trim();
  try { int points=Integer.parseInt(value); return points>0&&points<=100000?points:fallback; } catch(Exception ignored){ return fallback; }
 }
 private List<Map<String,Object>> activeBanners(){
  LocalDateTime now=LocalDateTime.now(zone);
  // An activity is optional for banners; an unbound banner is display-only.
  return db.queryForList("select ci.*,a.title activity_title,q.name questionnaire_name from content_items ci left join activities a on a.id=ci.activity_id left join questionnaires q on q.id=ci.questionnaire_id where ci.content_type='BANNER' and ci.enabled=true and ci.image_url is not null and trim(ci.image_url)<>'' and ci.start_time is not null and ci.end_time is not null and #{} >= ci.start_time and #{} <= ci.end_time order by ci.sort_order,ci.id",now,now);
 }
 public Map<String,Object> dashboardTrends(String dimension){
  String d=Set.of("year","month","day").contains(dimension)?dimension:"month"; LocalDate today=LocalDate.now(zone); LocalDate start=d.equals("year")?today.withDayOfYear(1).minusYears(4):d.equals("month")?today.withDayOfMonth(1).minusMonths(11):today.minusDays(29); LocalDate end=today.plusDays(1); String format=d.equals("year")?"%Y":d.equals("month")?"%Y-%m":"%Y-%m-%d";
  List<String> labels=new ArrayList<>(); DateTimeFormatter formatter=DateTimeFormatter.ofPattern(d.equals("year")?"yyyy":d.equals("month")?"yyyy-MM":"yyyy-MM-dd"); LocalDate cursor=start; while(cursor.isBefore(end)){labels.add(cursor.format(formatter));cursor=d.equals("year")?cursor.plusYears(1):d.equals("month")?cursor.plusMonths(1):cursor.plusDays(1);}
  Map<String,Integer> users=counts("select date_format(created_at,'"+format+"') bucket,count(*) value from users where created_at>=#{} and created_at<#{} group by bucket",start,end);
  Map<String,Integer> registrations=counts("select date_format(registered_at,'"+format+"') bucket,count(*) value from activity_participations where registered_at>=#{} and registered_at<#{} group by bucket",start,end);
  Map<String,Integer> active=counts("select bucket,count(distinct user_id) value from (select user_id,created_at event_at from point_logs union all select user_id,created_at event_at from orders union all select user_id,registered_at event_at from activity_participations union all select user_id,submitted_at event_at from questionnaire_responses) events where event_at>=#{} and event_at<#{} group by bucket",start,end,format);
  return Map.of("dimension",d,"labels",labels,"newUsers",labels.stream().map(x->users.getOrDefault(x,0)).toList(),"activeUsers",labels.stream().map(x->active.getOrDefault(x,0)).toList(),"registrations",labels.stream().map(x->registrations.getOrDefault(x,0)).toList());
 }
 private Map<String,Integer> counts(String sql,LocalDate start,LocalDate end,Object...suffix){String query=suffix.length>0?sql.replace("select bucket,count", "select date_format(event_at,'"+suffix[0]+"') bucket,count"):sql;List<Object> args=new ArrayList<>();args.add(Timestamp.valueOf(start.atStartOfDay()));args.add(Timestamp.valueOf(end.atStartOfDay()));Map<String,Integer> out=new HashMap<>();for(Map<String,Object> row:db.queryForList(query,args.toArray()))out.put(String.valueOf(row.get("bucket")),((Number)row.get("value")).intValue());return out;}

 @Transactional public Map<String,Object> registerActivity(Long uid,Long aid,String phone){
  String normalized=nonBlank(phone);if(normalized==null||!normalized.matches("1[3-9]\\d{9}"))throw new BusinessException("INVALID_PHONE","请输入正确的手机号");
  Map<String,Object> user=one("select * from users where id=#{} for update",uid);if(!profileCompleteForRegistration(user))throw new BusinessException("PROFILE_INCOMPLETE","请先完善个人信息后再报名");Map<String,Object> lockedActivity=one("select * from activities where id=#{} for update",aid);
  Map<String,Object>a=activity(aid,uid);String existing=String.valueOf(a.get("participation_status"));if(Set.of("REGISTERED","CHECKED_IN","PENDING_REVIEW","REJECTED").contains(existing))return a;
  LocalDateTime now=LocalDateTime.now(zone);if(!"PUBLISHED".equals(a.get("status"))||before(now,a.get("signup_start"))||after(now,a.get("signup_end")))throw new BusinessException("REGISTRATION_CLOSED","当前不在报名时间内");
  boolean requiresReview=Boolean.TRUE.equals(asBoolean(lockedActivity.get("review_required")));int limit=lockedActivity.get("participant_limit") instanceof Number value?value.intValue():0;if(!requiresReview&&limit>0&&count("select count(*) from activity_participations where activity_id=#{} and status in ('REGISTERED','CHECKED_IN')",aid)>=limit)throw new BusinessException("PARTICIPANT_LIMIT_REACHED","报名人数已满");String participationStatus=requiresReview?"PENDING_REVIEW":"REGISTERED";
  db.update("insert into activity_participations(user_id,activity_id,status,registered_at,registration_phone) values(#{},#{},#{},#{},#{})",uid,aid,participationStatus,now,normalized);
  if(textOrNull(user.get("phone"))==null){db.update("update users set phone=#{} where id=#{}",normalized,uid);Map<String,Object> completed=one("select * from users where id=#{}",uid);if(profileComplete(completed)&&!Boolean.TRUE.equals(asBoolean(completed.get("profile_rewarded")))){int reward=rewardPoints("REWARD_PROFILE",100);award(uid,reward,"PROFILE","PROFILE",String.valueOf(uid),"profile:"+uid,"完善个人资料获得"+reward+"积分",null);db.update("update users set profile_rewarded=true where id=#{}",uid);}}
  return activity(aid,uid);
 }
 @Transactional public Map<String,Object> registerActivity(Long uid,Long aid){return registerActivity(uid,aid,"13800000000");}
 public String qrToken(Long aid){String body=String.valueOf(aid);return body+":"+sign(body);}
 @Transactional public Map<String,Object> verifyActivity(Long uid,String token,String method){Long aid=validatedQrActivityId(token);Map<String,Object>a=activity(aid,uid);String mode=String.valueOf(a.getOrDefault("checkin_mode","QR"));if("BOTH".equals(mode)){String status=String.valueOf(a.get("participation_status"));if("CHECKED_IN".equals(status))return existingCheckIn(uid,aid);if(!"REGISTERED".equals(status))throw new BusinessException("NOT_REGISTERED","请先报名活动");LocalDateTime now=LocalDateTime.now(zone);if(beforeCheckInDate(now,a.get("start_time"))||after(now,a.get("end_time")))throw new BusinessException("ACTIVITY_NOT_RUNNING","当前不在活动核销时间内");Map<String,Object> pending=new LinkedHashMap<>();pending.put("requiresLocation",true);pending.put("activityId",aid);return pending;}if(!"QR".equals(mode))throw new BusinessException("CHECKIN_METHOD_NOT_ALLOWED","该活动签到方式已停用，请重新设置为二维码或二维码+定位");return completeActivityCheckIn(uid,aid,a,"QR",null,null,null,null);}
 @Transactional public Map<String,Object> locationCheckIn(Long uid,Long aid,double latitude,double longitude,double accuracy,String token){if(!Double.isFinite(latitude)||!Double.isFinite(longitude)||!Double.isFinite(accuracy)||Math.abs(latitude)>90||Math.abs(longitude)>180||accuracy<0)throw new BusinessException("INVALID_LOCATION","定位数据无效");Map<String,Object>a=activity(aid,uid);String mode=String.valueOf(a.getOrDefault("checkin_mode","QR"));if(!"BOTH".equals(mode))throw new BusinessException("CHECKIN_METHOD_NOT_ALLOWED","该活动仅支持二维码签到");if(!Objects.equals(validatedQrActivityId(token),aid))throw new BusinessException("INVALID_QR","核销码与活动不匹配");if(a.get("latitude")==null||a.get("longitude")==null)throw new BusinessException("ACTIVITY_LOCATION_MISSING","活动签到地点尚未配置");double targetLatitude=((Number)a.get("latitude")).doubleValue(),targetLongitude=((Number)a.get("longitude")).doubleValue();double distance=distanceMeters(latitude,longitude,targetLatitude,targetLongitude);double radius=a.get("checkin_radius_m") instanceof Number n?n.doubleValue():200;if(distance>radius)throw new BusinessException("OUTSIDE_CHECKIN_RANGE","距离活动地点约"+Math.round(distance)+"米，超出"+Math.round(radius)+"米签到范围");return completeActivityCheckIn(uid,aid,a,"LOCATION",latitude,longitude,accuracy,distance);}

 private Long validatedQrActivityId(String token){String[] p=token==null?new String[0]:token.split(":");if(p.length!=2||!constant(sign(p[0]),p[1]))throw new BusinessException("INVALID_QR","核销码无效");return parseLongObj(p[0]);}

 private Map<String,Object> completeActivityCheckIn(Long uid,Long aid,Map<String,Object>a,String method,Double latitude,Double longitude,Double accuracy,Double distance){
  // A participation can only transition from REGISTERED to CHECKED_IN once.
  // Return the existing record before validating the activity window so retries
  // remain idempotent even when the retry happens after the activity ends.
  if("CHECKED_IN".equals(String.valueOf(a.get("participation_status"))))return existingCheckIn(uid,aid);
  LocalDateTime now=LocalDateTime.now(zone);
  if(beforeCheckInDate(now,a.get("start_time"))||after(now,a.get("end_time")))throw new BusinessException("ACTIVITY_NOT_RUNNING","当前不在活动核销时间内");
  int n=db.update("update activity_participations set status='CHECKED_IN',checked_in_at=#{},checkin_method=#{},checkin_latitude=#{},checkin_longitude=#{},checkin_accuracy_m=#{},checkin_distance_m=#{} where user_id=#{} and activity_id=#{} and status='REGISTERED'",now,method,latitude,longitude,accuracy,distance,uid,aid);
  if(n==0){
   Map<String,Object> existing;
   try{existing=new LinkedHashMap<>(one("select * from activity_participations where user_id=#{} and activity_id=#{}",uid,aid));}
   catch(BusinessException e){if("NOT_FOUND".equals(e.code))throw new BusinessException("NOT_REGISTERED","请先报名活动");throw e;}
   if(!"CHECKED_IN".equals(existing.get("status")))throw new BusinessException("NOT_REGISTERED","请先报名活动");
   existing.put("alreadyCheckedIn",true);
   return existing;
  }
  int points=a.get("points") instanceof Number nPoints?nPoints.intValue():100;
  award(uid,points,"ACTIVITY","ACTIVITY",String.valueOf(aid),"activity:"+aid+":user:"+uid,"参加“"+a.get("title")+"”核销奖励",null);
  Map<String,Object> result=new LinkedHashMap<>(one("select * from activity_participations where user_id=#{} and activity_id=#{}",uid,aid));
  result.put("points",points);
  return result;
 }

 private Map<String,Object> existingCheckIn(Long uid,Long aid){Map<String,Object> existing=new LinkedHashMap<>(one("select * from activity_participations where user_id=#{} and activity_id=#{}",uid,aid));existing.put("alreadyCheckedIn",true);return existing;}

 static double distanceMeters(double lat1,double lon1,double lat2,double lon2){double earth=6371000;double p1=Math.toRadians(lat1),p2=Math.toRadians(lat2);double dp=Math.toRadians(lat2-lat1),dl=Math.toRadians(lon2-lon1);double h=Math.sin(dp/2)*Math.sin(dp/2)+Math.cos(p1)*Math.cos(p2)*Math.sin(dl/2)*Math.sin(dl/2);return earth*2*Math.atan2(Math.sqrt(h),Math.sqrt(1-h));}
 @Transactional public Map<String,Object> dailyCheckIn(Long uid){LocalDate date=LocalDate.now(zone);int points=rewardPoints("REWARD_DAILY_CHECKIN",10);db.update("insert into daily_checkins(user_id,check_date,points) values(#{},#{},#{})",uid,date,points);award(uid,points,"DAILY_CHECKIN","CHECKIN",date.toString(),"checkin:"+uid+":"+date,"每日签到获得"+points+"积分",null);return checkinSummary(uid,date.getYear(),date.getMonthValue());}
 public Map<String,Object> checkinSummary(Long uid,int year,int month){YearMonth ym=YearMonth.of(year,month);List<Map<String,Object>> days=db.queryForList("select check_date,points,created_at from daily_checkins where user_id=#{} and check_date between #{} and #{} order by check_date",uid,ym.atDay(1),ym.atEndOfMonth());return Map.of("year",year,"month",month,"days",days,"count",days.size(),"todayChecked",days.stream().anyMatch(x->LocalDate.now(zone).equals(toDate(x.get("check_date")))));}
 public Map<String,Object> activeQuestionnaire(Long uid){
  List<Map<String,Object>> rows=db.queryForList("select q.* from questionnaires q where q.id=(select selected.id from questionnaires selected where selected.status='PUBLISHED' and now() between selected.start_time and selected.end_time order by selected.pinned desc,selected.start_time desc,selected.id desc limit 1) and not exists (select 1 from questionnaire_responses r where r.user_id=#{} and r.questionnaire_id=q.id) and not exists (select 1 from questionnaire_popup_dismissals d where d.user_id=#{} and d.questionnaire_id=q.id)",uid,uid);
  return rows.isEmpty()?null:questionnaireResult(rows.get(0),null);
 }
 public Map<String,Object> availableQuestionnaire(Long uid){
  Map<String,Object> active=first("select q.* from questionnaires q where q.status='PUBLISHED' and now() between q.start_time and q.end_time order by q.pinned desc,q.start_time desc,q.id desc limit 1");
  if(active==null)return null;
  return questionnaireResult(active,questionnaireResponse(uid,active.get("id")));
 }
 public Map<String,Object> questionnaire(Long uid,Long qid){
  Map<String,Object> response=questionnaireResponse(uid,qid);
  Map<String,Object> row=response!=null
      ?one("select q.* from questionnaires q where q.id=#{}",qid)
      :one("select q.* from questionnaires q where q.id=#{} and q.status='PUBLISHED' and now() between q.start_time and q.end_time",qid);
  return questionnaireResult(row,response);
 }
 private Map<String,Object> questionnaireResponse(Long uid,Object questionnaireId){
  return first("select questionnaire_id,answers_json from questionnaire_responses where user_id=#{} and questionnaire_id=#{} order by submitted_at desc,id desc limit 1",uid,questionnaireId);
 }
 private Map<String,Object> questionnaireResult(Map<String,Object> source,Map<String,Object> response){
  Map<String,Object> q=new LinkedHashMap<>(source);
  Object id=q.get("id");
  String explicit=textOrNull(q.get("popup_image_url"));
  q.put("effective_image_url",explicit==null?firstContentImage("DEFAULT_QUESTIONNAIRE_IMAGE"):explicit);
  q.put("completedThisMonth",response!=null);
  q.put("completed",response!=null);
  Map<String,Object> answers=response==null?null:readSubmittedAnswers(response.get("answers_json"));
  if(answers==null){
   q.put("questions",db.queryForList("select * from questionnaire_questions where questionnaire_id=#{} and deleted_at is null order by sort_order,id",id));
  }else{
   q.put("submittedAnswers",answers);
   // Keep deleted questions visible when they have an answer in this submission.
   q.put("questions",db.queryForList("select * from questionnaire_questions where questionnaire_id=#{} order by sort_order,id",id)
       .stream().filter(question->question.get("deleted_at")==null || answers.containsKey(String.valueOf(question.get("id")))).toList());
  }
  return q;
 }
 private Map<String,Object> readSubmittedAnswers(Object raw){
  if(raw==null)return Map.of();
  try{
   Map<String,Object> answers=json.readValue(String.valueOf(raw),new TypeReference<Map<String,Object>>(){});
   return answers==null?Map.of():answers;
  }catch(JsonProcessingException e){
   return Map.of();
  }
 }
 @Transactional public void dismissQuestionnairePopup(Long uid,Long qid){one("select id from questionnaires where id=#{}",qid);db.update("insert into questionnaire_popup_dismissals(user_id,questionnaire_id,dismissed_at) values(#{},#{},#{}) on duplicate key update dismissed_at=values(dismissed_at)",uid,qid,LocalDateTime.now(zone));}
 @Transactional public Map<String,Object> submitQuestionnaire(Long uid,Long qid,Object answers){Map<String,Object>q=one("select * from questionnaires where id=#{} and status='PUBLISHED' and now() between start_time and end_time",qid);one("select id from users where id=#{} for update",uid);if(first("select id from questionnaire_responses where questionnaire_id=#{} and user_id=#{} limit 1",qid,uid)!=null)throw new BusinessException("QUESTIONNAIRE_ALREADY_SUBMITTED","该调查问卷已经填写过");validateAnswers(qid,answers);int rewardPoints=q.get("reward_points") instanceof Number n?n.intValue():100;String ym=YearMonth.now(zone).toString();String encoded=write(answers);db.update("insert into questionnaire_responses(questionnaire_id,user_id,response_month,answers_json,reward_points,submitted_at) values(#{},#{},#{},#{},#{},#{})",qid,uid,ym,encoded,rewardPoints,LocalDateTime.now(zone));award(uid,rewardPoints,"QUESTIONNAIRE","QUESTIONNAIRE",String.valueOf(qid),"questionnaire:"+uid+":"+qid,"完成“"+q.get("name")+"”获得"+rewardPoints+"积分",null);Map<String,Object> result=new LinkedHashMap<>(profile(uid));result.put("questionnaireRewardPoints",rewardPoints);return result;}

 @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> exchange(Long uid,Long pid,String requestId){
  Map<String,Object> existing=first("select * from orders where user_id=#{} and idempotency_key=#{}",uid,requestId);if(existing!=null)return existing;
  activateScheduledProducts();Map<String,Object> p=one("select * from products where id=#{} and status in ('ON_SALE','SCHEDULED') for update",pid);if("SCHEDULED".equals(String.valueOf(p.get("status")))){Integer notStarted=db.queryForObject("select case when publish_at is null or publish_at>now() then 1 else 0 end from products where id=#{}",Integer.class,pid);if(!Integer.valueOf(0).equals(notStarted))throw new BusinessException("PRODUCT_NOT_STARTED","商品尚未到开兑时间");}Map<String,Object> u=one("select * from users where id=#{} for update",uid);
  // Recheck after the locks: another request may have committed while this request waited.
  existing=first("select * from orders where user_id=#{} and idempotency_key=#{}",uid,requestId);if(existing!=null)return existing;
  int cost=((Number)p.get("points_cost")).intValue();if(((Number)u.get("points")).intValue()<cost)throw new BusinessException("INSUFFICIENT_POINTS","积分不足");
  String type=String.valueOf(p.getOrDefault("product_type","PHYSICAL"));Map<String,Object> coupon=null;LocalDateTime now=LocalDateTime.now(zone);
  if("PHYSICAL".equals(type)){if(db.update("update products set stock=stock-1,locked_stock=locked_stock+1 where id=#{} and stock>0",pid)!=1)throw new BusinessException("OUT_OF_STOCK","商品已兑完");}
  else{
   int limit=p.get("per_user_limit") instanceof Number n?n.intValue():1;
   String period=String.valueOf(p.getOrDefault("claim_period","LIFETIME")).toUpperCase(Locale.ROOT);
   if(limit>0&&claimCount(uid,pid,period,now)>=limit)throw new BusinessException("CLAIM_LIMIT_REACHED","已达到该商品当前周期的领取上限");
   coupon=first("select * from product_coupon_codes where product_id=#{} and status='AVAILABLE' order by id limit 1 for update",pid);if(coupon==null)throw new BusinessException("OUT_OF_STOCK","券码已领完");
  }
  String no="YL"+System.currentTimeMillis()+UUID.randomUUID().toString().substring(0,6);Map<String,Object> selectedCoupon=coupon;
  Long oid=db.insert("insert into orders(order_no,user_id,product_id,product_type,coupon_code_id,coupon_code_snapshot,points,status,expire_at,idempotency_key,product_name,product_cover_url,phone_snapshot,picked_at) values(#{},#{},#{},#{},#{},#{},#{},#{},#{},#{},#{},#{},#{},#{})",no,uid,pid,type,selectedCoupon==null?null:((Number)selectedCoupon.get("id")).longValue(),selectedCoupon==null?null:String.valueOf(selectedCoupon.get("code_value")),cost,selectedCoupon==null?"PENDING":"PICKED_UP",selectedCoupon==null?now.plusDays(30):null,requestId,String.valueOf(p.get("name")),p.get("cover_url"),u.get("phone"),selectedCoupon==null?null:now);
  if(coupon!=null&&db.update("update product_coupon_codes set status='ASSIGNED',order_id=#{},user_id=#{},assigned_at=#{} where id=#{} and status='AVAILABLE'",oid,uid,now,coupon.get("id"))!=1)throw new BusinessException("OUT_OF_STOCK","券码已被领取");
  spend(uid,cost,oid,"order:"+oid,"兑换“"+p.get("name")+"”扣除积分");return one("select * from orders where id=#{}",oid);
 }
 private int claimCount(Long uid,Long pid,String period,LocalDateTime now){
  if("LIFETIME".equals(period))return count("select count(*) from orders where user_id=#{} and product_id=#{} and status<>'CANCELED'",uid,pid);
  LocalDateTime start=claimPeriodStart(now,period);
  return count("select count(*) from orders where user_id=#{} and product_id=#{} and status<>'CANCELED' and created_at>=#{}",uid,pid,start);
 }
 LocalDateTime claimPeriodStart(LocalDateTime now,String period){
  return switch(period){
   case "DAILY" -> now.toLocalDate().atStartOfDay();
   case "WEEKLY" -> now.toLocalDate().with(DayOfWeek.MONDAY).atStartOfDay();
   case "MONTHLY" -> now.withDayOfMonth(1).toLocalDate().atStartOfDay();
   case "QUARTERLY" -> now.withMonth(((now.getMonthValue()-1)/3)*3+1).withDayOfMonth(1).toLocalDate().atStartOfDay();
   case "YEARLY" -> now.withDayOfYear(1).toLocalDate().atStartOfDay();
   default -> throw new BusinessException("INVALID_CLAIM_PERIOD","每人限领周期配置无效");
  };
 }
 @Transactional public Map<String,Object> finishOrder(Long oid,Long adminId){if(db.update("update orders set status='PICKED_UP',picked_at=#{},operator_admin_id=#{} where id=#{} and status='PENDING'",LocalDateTime.now(zone),adminId,oid)!=1)throw new BusinessException("ORDER_FINAL","订单已处理");db.update("update products p join orders o on o.product_id=p.id set p.locked_stock=p.locked_stock-1,p.redeemed_stock=p.redeemed_stock+1 where o.id=#{} and p.locked_stock>0",oid);return one("select * from orders where id=#{}",oid);}
 @Transactional public Map<String,Object> finishOrders(Collection<Long> orderIds,Long adminId){
  if(orderIds==null||orderIds.isEmpty())throw new BusinessException("INVALID_ORDER_IDS","请选择要核销的订单");
  if(orderIds.size()>500)throw new BusinessException("TOO_MANY_ORDERS","一次最多核销500个订单");
  LinkedHashSet<Long> uniqueIds=new LinkedHashSet<>();
  for(Long id:orderIds)if(id==null||id<=0||!uniqueIds.add(id))throw new BusinessException("INVALID_ORDER_IDS","订单列表包含无效或重复订单");
  List<Long> ids=new ArrayList<>(uniqueIds);
  String placeholders=db.bindings(ids.size());
  List<Map<String,Object>> locked=db.queryForList("select id,product_id,status from orders where id in ("+placeholders+") order by id for update",ids.toArray());
  if(locked.size()!=ids.size())throw new BusinessException("ORDER_NOT_FOUND","部分订单不存在，请刷新列表后重试");
  for(Map<String,Object> order:locked)if(!"PENDING".equals(order.get("status")))throw new BusinessException("ORDER_FINAL","部分订单已处理，请刷新列表后重试");

  LocalDateTime now=LocalDateTime.now(zone);
  for(Long id:ids)if(db.update("update orders set status='PICKED_UP',picked_at=#{},operator_admin_id=#{} where id=#{} and status='PENDING'",now,adminId,id)!=1)throw new BusinessException("ORDER_FINAL","部分订单已处理，请刷新列表后重试");
  Map<Long,Integer> quantityByProduct=new TreeMap<>();
  for(Map<String,Object> order:locked){Long productId=((Number)order.get("product_id")).longValue();quantityByProduct.merge(productId,1,Integer::sum);}
  for(Map.Entry<Long,Integer> entry:quantityByProduct.entrySet()){
   int quantity=entry.getValue();
   if(db.update("update products set locked_stock=locked_stock-#{},redeemed_stock=redeemed_stock+#{} where id=#{} and locked_stock>=#{}",quantity,quantity,entry.getKey(),quantity)!=1)throw new BusinessException("STOCK_LEDGER_ERROR","商品锁定库存不足，批量核销已取消");
  }
  List<Map<String,Object>> updated=db.queryForList("select * from orders where id in ("+placeholders+")",ids.toArray());
  Map<Long,Map<String,Object>> byId=new HashMap<>();for(Map<String,Object> order:updated)byId.put(((Number)order.get("id")).longValue(),order);
  List<Map<String,Object>> ordered=ids.stream().map(byId::get).filter(Objects::nonNull).toList();
  Map<String,Object> result=new LinkedHashMap<>();result.put("pickedUp",ordered.size());result.put("orders",ordered);return result;
 }
 @Transactional public Map<String,Object> cancelOrders(Collection<Long> orderIds,String reason,Long adminId){
  if(orderIds==null||orderIds.isEmpty())throw new BusinessException("INVALID_ORDER_IDS","请选择要取消的订单");
  if(orderIds.size()>500)throw new BusinessException("TOO_MANY_ORDERS","一次最多取消500个订单");
  LinkedHashSet<Long> uniqueIds=new LinkedHashSet<>();
  for(Long id:orderIds)if(id==null||id<=0||!uniqueIds.add(id))throw new BusinessException("INVALID_ORDER_IDS","订单列表包含无效或重复订单");
  if(reason==null||reason.isBlank())throw new BusinessException("INVALID_CANCEL_REASON","必须填写取消原因");
  if(reason.codePointCount(0,reason.length())>300)throw new BusinessException("INVALID_CANCEL_REASON","取消原因不能超过300个字符");
  List<Long> ids=new ArrayList<>(uniqueIds);
  String placeholders=db.bindings(ids.size());
  List<Map<String,Object>> locked=db.queryForList("select id,status from orders where id in ("+placeholders+") order by id for update",ids.toArray());
  if(locked.size()!=ids.size())throw new BusinessException("ORDER_NOT_FOUND","部分订单不存在，请刷新列表后重试");
  for(Map<String,Object> order:locked)if(!"PENDING".equals(order.get("status")))throw new BusinessException("ORDER_FINAL","部分订单已处理，请刷新列表后重试");

  List<Map<String,Object>> cancelled=new ArrayList<>();
  for(Long id:ids)cancelled.add(cancelOrder(id,reason,adminId));
  Map<String,Object> result=new LinkedHashMap<>();result.put("cancelled",cancelled.size());result.put("orders",cancelled);return result;
 }
 @Transactional public Map<String,Object> cancelOrder(Long oid,String reason,Long adminId){if(reason!=null&&reason.codePointCount(0,reason.length())>300)throw new BusinessException("INVALID_CANCEL_REASON","取消原因不能超过300个字符");Map<String,Object>o=one("select * from orders where id=#{} for update",oid);if(!"PHYSICAL".equals(String.valueOf(o.getOrDefault("product_type","PHYSICAL"))))throw new BusinessException("COUPON_ORDER_FINAL","券码已发放，不能取消或撤销");if(!"PENDING".equals(o.get("status")))throw new BusinessException("ORDER_FINAL","订单已处理");db.update("update orders set status='CANCELED',canceled_at=#{},cancel_reason=#{},operator_admin_id=#{} where id=#{}",LocalDateTime.now(zone),reason,adminId,oid);db.update("update products set stock=stock+1,locked_stock=locked_stock-1 where id=#{} and locked_stock>0",o.get("product_id"));refund(oid,((Number)o.get("user_id")).longValue(),String.valueOf(o.get("product_name")));return one("select * from orders where id=#{}",oid);}
 @Transactional public Map<String,Object> cancelOrRevertOrder(Long oid,String reason,Long adminId){Map<String,Object> o=one("select * from orders where id=#{} for update",oid);if(!"PHYSICAL".equals(String.valueOf(o.getOrDefault("product_type","PHYSICAL"))))throw new BusinessException("COUPON_ORDER_FINAL","券码已发放，不能取消或撤销");String status=String.valueOf(o.get("status"));if("PENDING".equals(status))return cancelOrder(oid,reason,adminId);if(!"PICKED_UP".equals(status))throw new BusinessException("ORDER_FINAL","该订单不能执行此操作");if(db.update("update orders set status='PENDING',reopened_at=#{},operator_admin_id=#{},picked_at=null where id=#{} and status='PICKED_UP'",LocalDateTime.now(zone),adminId,oid)!=1)throw new BusinessException("ORDER_FINAL","订单状态已变化");if(db.update("update products set locked_stock=locked_stock+1,redeemed_stock=redeemed_stock-1 where id=#{} and redeemed_stock>0",o.get("product_id"))!=1)throw new BusinessException("STOCK_LEDGER_ERROR","商品库存账异常");return one("select * from orders where id=#{}",oid);}
 @Scheduled(cron="0 10 0 * * *",zone="Asia/Shanghai") public void scheduled(){expireOrders();expireAll();}
 @Scheduled(cron="0 * * * * *",zone="Asia/Shanghai") public void publishScheduledProducts(){activateScheduledProducts();}
 public void activateScheduledProducts(){db.update("update products set status='ON_SALE',publish_mode='IMMEDIATE',publish_at=null where status='SCHEDULED' and publish_mode='SCHEDULED' and publish_at<=now()");}
 public void expireOrders(){for(Map<String,Object>o:db.queryForList("select id from orders where status='PENDING' and expire_at<=now()"))try{cancelOrder(((Number)o.get("id")).longValue(),"逾期未领取",null);}catch(RuntimeException ignored){}}
 public void expireAll(){for(Map<String,Object>u:db.queryForList("select distinct user_id from point_lots where available_amount>0 and expires_at<=now()"))expireUser(((Number)u.get("user_id")).longValue());}
 @Transactional public void expireUser(Long uid){List<Map<String,Object>> lots=db.queryForList("select * from point_lots where user_id=#{} and available_amount>0 and expires_at<=now() for update",uid);int n=lots.stream().mapToInt(x->((Number)x.get("available_amount")).intValue()).sum();if(n==0)return;db.update("update point_lots set available_amount=0 where user_id=#{} and available_amount>0 and expires_at<=now()",uid);db.update("update users set points=greatest(points-#{},0) where id=#{}",n,uid);insertLog(uid,-n,"EXPIRED","YEAR",String.valueOf(Year.now(zone).getValue()-1),"expire:"+uid+":"+LocalDate.now(zone),"年度积分到期清零",null,null);}

 @Transactional public Map<String,Object> createOrUpdateUser(String openid,String nickname,String avatar,String phone){String nNickname=nonNickname(nickname),nAvatar=nonBlank(avatar),nPhone=nonBlank(phone);Map<String,Object>u=first("select * from users where openid=#{} for update",openid);if(u==null){Long id=db.insert("insert into users(openid,nickname,avatar_url,phone,points) values(#{},#{},#{},#{},0)",openid,nNickname,nAvatar,nPhone);award(id,100,"REGISTER","USER",String.valueOf(id),"register:"+id,"首次注册小程序",null);return profile(id);}Long id=((Number)u.get("id")).longValue();db.update("update users set nickname=coalesce(#{},nickname),avatar_url=coalesce(#{},avatar_url),phone=coalesce(#{},phone) where id=#{}",nNickname,nAvatar,nPhone,id);award(id,100,"REGISTER","USER",String.valueOf(id),"register:"+id,"首次注册小程序",null);return profile(id);}
 @Transactional public Map<String,Object> bindPhone(Long uid,String phone){
  String normalized=nonBlank(phone);if(normalized==null)throw new BusinessException("PHONE_REQUIRED","请授权手机号");
  Map<String,Object> current=one("select * from users where id=#{} for update",uid);String openid=String.valueOf(current.get("openid"));
  Map<String,Object> existing=first("select * from users where phone=#{} and id<>#{} for update",normalized,uid);
  if(existing!=null){
   Long existingId=((Number)existing.get("id")).longValue();
   // Keep the phone owner's account and rebind this WeChat openid to it.
   db.update("update users set openid=#{} where id=#{}", "unlinked:"+uid+":"+UUID.randomUUID(), uid);
   db.update("update users set openid=#{},phone=#{} where id=#{}", openid, normalized, existingId);
   award(existingId,100,"REGISTER","USER",String.valueOf(existingId),"register:"+existingId,"首次注册小程序",null);
   Map<String,Object> result=new LinkedHashMap<>(profile(existingId));
   result.put("phoneAlreadyRegistered",true);
   return result;
  }
  Map<String,Object> result=new LinkedHashMap<>(createOrUpdateUser(openid,null,null,normalized));
  result.put("phoneAlreadyRegistered",false);
  return result;
 }
 private String nonBlank(String value){return value==null||value.isBlank()?null:value.trim();}
 private String nonNickname(String value){String normalized=nonBlank(value);return normalized!=null&&Set.of("微信用户","测试用户","未设置昵称").contains(normalized)?null:normalized;}
 @Transactional public Map<String,Object> adminAdjust(Long uid,int delta,String reason,Long adminId){if(delta==0)throw new BusinessException("INVALID_POINTS","调整值不能为0");String key="admin:"+adminId+":"+UUID.randomUUID();if(delta>0)award(uid,delta,"ADMIN_ADD","ADMIN",String.valueOf(adminId),key,"管理员增加："+reason,adminId);else{expireUser(uid);Map<String,Object>u=one("select * from users where id=#{} for update",uid);if(((Number)u.get("points")).intValue()<-delta)throw new BusinessException("INSUFFICIENT_POINTS","扣减值超过余额");int left=-delta;for(Map<String,Object>lot:db.queryForList("select * from point_lots where user_id=#{} and available_amount>0 and expires_at>now() order by expires_at,id for update",uid)){int take=Math.min(left,((Number)lot.get("available_amount")).intValue());db.update("update point_lots set available_amount=available_amount-#{} where id=#{}",take,lot.get("id"));left-=take;if(left==0)break;}db.update("update users set points=points+#{} where id=#{}",delta,uid);insertLog(uid,delta,"ADMIN_SUBTRACT","ADMIN",String.valueOf(adminId),key,"管理员减少："+reason,adminId,null);}return profile(uid);}
 @Transactional public Map<String,Object> manualCheckIn(Long uid,Long aid){Map<String,Object>a=activity(aid,uid);int n=db.update("update activity_participations set status='CHECKED_IN',checked_in_at=#{},checkin_method='ADMIN' where user_id=#{} and activity_id=#{} and status='REGISTERED'",LocalDateTime.now(zone),uid,aid);if(n==0){Map<String,Object>p=one("select * from activity_participations where user_id=#{} and activity_id=#{}",uid,aid);if(!"CHECKED_IN".equals(p.get("status")))throw new BusinessException("NOT_REGISTERED","用户未报名");return p;}int points=a.get("points") instanceof Number nPoints?nPoints.intValue():100;award(uid,points,"ACTIVITY","ACTIVITY",String.valueOf(aid),"activity:"+aid+":user:"+uid,"参加“"+a.get("title")+"”管理员补签奖励",null);return one("select * from activity_participations where user_id=#{} and activity_id=#{}",uid,aid);}

 private void award(Long uid,int amount,String type,String bizType,String bizId,String key,String remark,Long admin){if(count("select count(*) from point_logs where idempotency_key=#{}",key)>0)return;issueAward(uid,amount,type,bizType,bizId,key,remark,admin);}
 private void issueAward(Long uid,int amount,String type,String bizType,String bizId,String key,String remark,Long admin){one("select id from users where id=#{} for update",uid);db.update("update users set points=points+#{} where id=#{}",amount,uid);LocalDateTime expiry=LocalDate.of(LocalDate.now(zone).getYear(),12,31).atTime(23,59,59);Long logId=insertLog(uid,amount,type,bizType,bizId,key,remark,admin,expiry);db.update("insert into point_lots(user_id,source_log_id,original_amount,available_amount,expires_at) values(#{},#{},#{},#{},#{})",uid,logId,amount,amount,expiry);}
 private void spend(Long uid,int amount,Long orderId,String key,String remark){expireUser(uid);Map<String,Object>u=one("select * from users where id=#{} for update",uid);if(((Number)u.get("points")).intValue()<amount)throw new BusinessException("INSUFFICIENT_POINTS","积分不足");int left=amount;for(Map<String,Object>lot:db.queryForList("select * from point_lots where user_id=#{} and available_amount>0 and expires_at>now() order by expires_at,id for update",uid)){int take=Math.min(left,((Number)lot.get("available_amount")).intValue());db.update("update point_lots set available_amount=available_amount-#{} where id=#{}",take,lot.get("id"));db.update("insert into point_lot_usages(order_id,lot_id,amount) values(#{},#{},#{})",orderId,lot.get("id"),take);left-=take;if(left==0)break;}if(left>0)throw new BusinessException("POINT_LEDGER_ERROR","积分批次不足，请联系管理员");db.update("update users set points=points-#{} where id=#{}",amount,uid);insertLog(uid,-amount,"EXCHANGE","ORDER",String.valueOf(orderId),key,remark,null,null);}
 private void refund(Long oid,Long uid,String product){int restored=0,expired=0;for(Map<String,Object>x:db.queryForList("select u.*,l.expires_at from point_lot_usages u join point_lots l on l.id=u.lot_id where u.order_id=#{} for update",oid)){int amount=((Number)x.get("amount")).intValue()-((Number)x.get("refunded_amount")).intValue();if(amount<=0)continue;if(toDateTime(x.get("expires_at")).isAfter(LocalDateTime.now(zone))){db.update("update point_lots set available_amount=available_amount+#{} where id=#{}",amount,x.get("lot_id"));restored+=amount;}else expired+=amount;db.update("update point_lot_usages set refunded_amount=refunded_amount+#{} where id=#{}",amount,x.get("id"));}if(restored>0)db.update("update users set points=points+#{} where id=#{}",restored,uid);String remark="“"+product+"”订单取消退还积分"+(expired>0?"，其中"+expired+"积分已过期":"");if(remark.length()>200)remark=remark.substring(0,200);insertLog(uid,restored,"EXCHANGE_CANCEL","ORDER",String.valueOf(oid),"refund:"+oid,remark,null,null);}
 private Long insertLog(Long uid,int amount,String type,String bizType,String bizId,String key,String remark,Long admin,LocalDateTime expiry){int balance=db.queryForObject("select points from users where id=#{}",Integer.class,uid);return db.insert("insert into point_logs(user_id,amount,balance,type,remark,biz_type,biz_id,idempotency_key,operator_admin_id,expires_at) values(#{},#{},#{},#{},#{},#{},#{},#{},#{},#{})",uid,amount,balance,type,remark,bizType,bizId,key,admin,expiry);}
 private void validateAnswers(Long qid,Object answers){if(!(answers instanceof Map<?,?> map))throw new BusinessException("INVALID_ANSWERS","请完成问卷");for(Map<String,Object>q:db.queryForList("select id,title,question_type,options_json,required,allow_other from questionnaire_questions where questionnaire_id=#{} and deleted_at is null",qid)){String key=String.valueOf(q.get("id"));Object raw=map.get(key);boolean required=Boolean.TRUE.equals(asBoolean(q.get("required")));boolean allowOther=Boolean.TRUE.equals(asBoolean(q.get("allow_other")));Object value=raw;String otherText="";if(raw instanceof Map<?,?> answer){value=answer.get("value");otherText=answer.get("otherText")==null?"":String.valueOf(answer.get("otherText")).trim();}boolean empty=value==null||(value instanceof String text&&text.isBlank())||(value instanceof Collection<?> selected&&selected.isEmpty());if(required&&empty)throw new BusinessException("REQUIRED_QUESTION","请完成必填题："+q.get("title"));if(empty)continue;if(allowOther){boolean choseOther=value instanceof Collection<?> selected?selected.stream().anyMatch(x->"其他".equals(String.valueOf(x))):"其他".equals(String.valueOf(value));if(choseOther&&otherText.isBlank())throw new BusinessException("OTHER_TEXT_REQUIRED","请填写其他内容："+q.get("title"));}if(!"TEXT".equals(q.get("question_type"))){List<String> options;try{options=json.readValue(String.valueOf(q.get("options_json")),new com.fasterxml.jackson.core.type.TypeReference<List<String>>(){});}catch(Exception e){options=List.of();}Collection<?> selected=value instanceof Collection<?> values?values:List.of(value);for(Object option:selected)if(!options.contains(String.valueOf(option))&&!(allowOther&&"其他".equals(String.valueOf(option))))throw new BusinessException("INVALID_ANSWER_OPTION","选项无效："+q.get("title"));}}}
 private String profileText(Map<String,Object> details,String key,Object existing){
  if(!details.containsKey(key))return textOrNull(existing);
  Object value=details.get(key);return textOrNull(value);
 }
 private String profileTextPreserve(Map<String,Object> details,String key,Object existing){
  String value=details.containsKey(key)?textOrNull(details.get(key)):null;
  return value==null?textOrNull(existing):value;
 }
 private String profileNicknamePreserve(Map<String,Object> details,String key,Object existing){
  Object raw=details.get(key);String value=details.containsKey(key)&&raw!=null?nonNickname(String.valueOf(raw)):null;
  return value==null?textOrNull(existing):value;
 }
 private String textOrNull(Object value){if(value==null)return null;String text=String.valueOf(value).trim();return text.isEmpty()?null:text;}
 private LocalDate profileBirthDate(Map<String,Object> details,Object existing){Object value=details.containsKey("birthDate")?details.get("birthDate"):existing;if(value==null||String.valueOf(value).isBlank())return null;try{LocalDate date=value instanceof java.sql.Date d?d.toLocalDate():value instanceof LocalDate d?d:LocalDate.parse(String.valueOf(value));if(date.isAfter(LocalDate.now(zone))||date.isBefore(LocalDate.now(zone).minusYears(150)))throw new IllegalArgumentException();return date;}catch(Exception e){throw new BusinessException("INVALID_BIRTH_DATE","请选择正确的出生日期");}}
 private Integer profileGradeYear(Map<String,Object> details,Object existing){Object value=details.containsKey("gradeYear")?details.get("gradeYear"):existing;if(value==null||String.valueOf(value).isBlank())return null;try{int year=Integer.parseInt(String.valueOf(value));if(year<1950||year>LocalDate.now(zone).getYear()+10)throw new IllegalArgumentException();return year;}catch(Exception e){throw new BusinessException("INVALID_GRADE_YEAR","请选择正确的级数");}}
 private String profilePhone(Map<String,Object> details,Object existing){String phone=details.containsKey("phone")?textOrNull(details.get("phone")):textOrNull(existing);if(phone!=null&&!phone.matches("1[3-9]\\d{9}"))throw new BusinessException("INVALID_PHONE","请输入正确的手机号");return phone;}
 private Integer ageFromBirthDate(Object value){if(value==null)return null;LocalDate birth=value instanceof java.sql.Date d?d.toLocalDate():(LocalDate)value;return Period.between(birth,LocalDate.now(zone)).getYears();}
 private boolean profileComplete(Map<String,Object> user){return profileComplete(textOrNull(user.get("real_name")),textOrNull(user.get("gender")),user.get("birth_date")==null?null:(user.get("birth_date") instanceof java.sql.Date d?d.toLocalDate():(LocalDate)user.get("birth_date")),asInteger(user.get("grade_year")),textOrNull(user.get("graduation_school")),textOrNull(user.get("major_direction")),textOrNull(user.get("city")),textOrNull(user.get("phone")));}
 private boolean profileCompleteForRegistration(Map<String,Object> user){String gender=textOrNull(user.get("gender"));return textOrNull(user.get("real_name"))!=null&&gender!=null&&Set.of("男","女").contains(gender)&&user.get("birth_date")!=null&&asInteger(user.get("grade_year"))!=null&&textOrNull(user.get("graduation_school"))!=null&&textOrNull(user.get("major_direction"))!=null&&textOrNull(user.get("city"))!=null;}
 private boolean profileComplete(String realName,String gender,LocalDate birthDate,Integer gradeYear,String graduationSchool,String majorDirection,String city,String phone){return realName!=null&&gender!=null&&Set.of("男","女").contains(gender)&&birthDate!=null&&gradeYear!=null&&graduationSchool!=null&&majorDirection!=null&&city!=null&&phone!=null;}
 private String firstContentImage(String type){List<Map<String,Object>> rows=db.queryForList("select image_url from content_items where content_type=#{} and enabled=true and image_url is not null and trim(image_url)<>'' order by id limit 1",type);return rows.isEmpty()?null:textOrNull(rows.get(0).get("image_url"));}
 private Integer asInteger(Object value){if(value==null)return null;if(value instanceof Number n)return n.intValue();try{return Integer.valueOf(String.valueOf(value));}catch(Exception e){return null;}}
 private Boolean asBoolean(Object value){if(value==null)return false;if(value instanceof Boolean b)return b;if(value instanceof Number n)return n.intValue()!=0;return Boolean.parseBoolean(String.valueOf(value));}
 private Map<String,Object> one(String sql,Object...a){try{return db.queryForMap(sql,a);}catch(EmptyResultDataAccessException e){throw new BusinessException("NOT_FOUND","数据不存在");}} private Map<String,Object> first(String sql,Object...a){List<Map<String,Object>>r=db.queryForList(sql,a);return r.isEmpty()?null:r.get(0);} private int count(String sql,Object...a){return db.queryForObject(sql,Integer.class,a);} private String write(Object o){try{return json.writeValueAsString(o);}catch(JsonProcessingException e){throw new BusinessException("INVALID_DATA","数据格式错误");}}
 private boolean before(LocalDateTime n,Object v){return v!=null&&n.isBefore(toDateTime(v));} private boolean beforeCheckInDate(LocalDateTime n,Object v){return v!=null&&n.isBefore(toDateTime(v).toLocalDate().atStartOfDay());} private boolean after(LocalDateTime n,Object v){return v!=null&&n.isAfter(toDateTime(v));} static LocalDateTime toDateTime(Object v){if(v instanceof Timestamp t)return t.toLocalDateTime();if(v instanceof LocalDateTime d)return d;throw new IllegalArgumentException("Unsupported database datetime type: "+(v==null?"null":v.getClass().getName()));} private LocalDate toDate(Object v){return v instanceof java.sql.Date d?d.toLocalDate():(LocalDate)v;}
 private long parseLong(String v){try{return Long.parseLong(v);}catch(Exception e){throw new BusinessException("INVALID_QR","核销码无效");}} private Long parseLongObj(String v){return parseLong(v);} private String sign(String b){try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(qrSecret,"HmacSHA256"));return Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(b.getBytes(StandardCharsets.UTF_8))).substring(0,22);}catch(Exception e){throw new IllegalStateException(e);}} private boolean constant(String a,String b){return java.security.MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
}
