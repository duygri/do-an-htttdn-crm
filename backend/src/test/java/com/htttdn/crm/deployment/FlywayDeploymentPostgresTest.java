package com.htttdn.crm.deployment;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.sql.*;
import static org.junit.jupiter.api.Assertions.*;

/** Only disposable localhost QA databases; never accepts a production URL. */
@EnabledIfEnvironmentVariable(named="CRM_FLYWAY_QA_URL",matches=".+")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FlywayDeploymentPostgresTest {
 private String url(String suffix){
  String url=System.getenv("CRM_FLYWAY_QA_URL")+suffix;
  if(!url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/crm_qa_[a-z0-9_]+"))throw new IllegalStateException("Disposable localhost crm_qa_ database required");
  return url;
 }
 private Flyway flyway(String suffix,boolean adopt,String... locations){return Flyway.configure().dataSource(url(suffix),System.getenv("CRM_FLYWAY_QA_USER"),System.getenv("CRM_FLYWAY_QA_PASSWORD")).locations(locations.length==0?new String[]{"classpath:db/migration"}:locations).cleanDisabled(true).baselineVersion("1").baselineOnMigrate(adopt).load();}
 private Connection connect(String suffix)throws SQLException{return DriverManager.getConnection(url(suffix),System.getenv("CRM_FLYWAY_QA_USER"),System.getenv("CRM_FLYWAY_QA_PASSWORD"));}
 private long scalar(String suffix,String sql)throws SQLException{try(var c=connect(suffix);var s=c.createStatement();var r=s.executeQuery(sql)){r.next();return r.getLong(1);}}
 private void execute(String suffix,String sql)throws SQLException{try(var c=connect(suffix);var s=c.createStatement()){s.execute(sql);}}
 @Test @Order(1) void freshSchemaAndRestart()throws Exception{
  var f=flyway("fresh",false);assertEquals(1,f.migrate().migrationsExecuted);
  assertEquals(49,scalar("fresh","select count(*) from information_schema.tables where table_schema='public'"));
  assertEquals(0,scalar("fresh","select count(*) from customers"));
  execute("fresh","insert into app_settings(setting_key,setting_value) values('qa.sentinel','kept')");
  assertEquals(0,f.migrate().migrationsExecuted);assertEquals(1,scalar("fresh","select count(*) from app_settings where setting_key='qa.sentinel' and setting_value='kept'"));
  assertThrows(Exception.class,f::clean);
 }
 @Test @Order(2) void adoptionIsExplicitAndPreservesBusinessData()throws Exception{
  var existing=flyway("legacy",false);existing.migrate();
  execute("legacy","insert into customers(full_name,email,password_hash,role) values('QA legacy','qa@example.invalid','not-a-real-password','CUSTOMER'); insert into orders(customer_id,order_code,total_amount,status) select customer_id,123456,2000000,'COMPLETED' from customers; insert into point_transactions(customer_id,txn_type,points) select customer_id,'ADJUST',500 from customers; drop table flyway_schema_history");
  assertThrows(Exception.class,existing::migrate);
  var adopted=flyway("legacy",true);assertEquals(0,adopted.migrate().migrationsExecuted);
  assertEquals(2000000,scalar("legacy","select total_amount from orders where order_code=123456"));
  assertEquals(500,scalar("legacy","select sum(points) from point_transactions"));
  assertEquals(1,scalar("legacy","select count(*) from flyway_schema_history where type='BASELINE' and version='1'"));
  assertEquals(0,flyway("legacy",false).migrate().migrationsExecuted);
 }
 @Test @Order(3) void checksumMismatchStopsMigration()throws Exception{
  long checksum=scalar("fresh","select checksum from flyway_schema_history where version='1'");
  try{execute("fresh","update flyway_schema_history set checksum=0 where version='1'");assertThrows(Exception.class,()->flyway("fresh",false).migrate());}
  finally{execute("fresh","update flyway_schema_history set checksum="+checksum+" where version='1'");}
 }
 @Test @Order(4) void failingMigrationRollsBackDdl()throws Exception{
  assertThrows(Exception.class,()->flyway("fresh",false,"classpath:db/migration","classpath:db/flyway-failure").migrate());
  assertEquals(0,scalar("fresh","select count(*) from information_schema.tables where table_name='qa_should_rollback'"));
  assertEquals(0,scalar("fresh","select count(*) from flyway_schema_history where version='2'"));
  assertEquals(0,flyway("fresh",false).migrate().migrationsExecuted);
 }
 @Test @Order(5) void unknownNonemptyDatabaseIsNotSilentlyAdopted()throws Exception{
  execute("unknown","create table unrelated_data(id integer)");
  assertThrows(Exception.class,()->flyway("unknown",false).migrate());
  assertEquals(0,scalar("unknown","select count(*) from information_schema.tables where table_name='customers'"));
 }
}
