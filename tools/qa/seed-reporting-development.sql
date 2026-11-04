-- Persistent synthetic reporting fixtures, authorized for the development database.
-- Run with psql as the database owner. No credentials belong in this file.
-- Existing records are not updated. Products stay HIDDEN; synthetic logins stay disabled.
-- These rows exercise read models, not payment processing, publication, or uploads.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '5s';
SET LOCAL TIME ZONE 'UTC';
SELECT pg_advisory_xact_lock(20261003, 1);

DO $seed$
DECLARE
  ns constant text := 'vpqa:2026-10-03:reporting-v1:';
  owner_id constant uuid := 'a1ebdc7a-d497-4334-9fed-309aec071b25';
  label constant text := 'QA 2026-10-03';
  anchor timestamptz := date_trunc('minute', clock_timestamp());
  role_user bigint;
  i integer;
  p uuid;
  u uuid;
  o uuid;
  item uuid;
  amount bigint;
  product_kind text;
  title text;
  state text;
  placed timestamptz;
  event_at timestamptz;
  expiry timestamptz;
  purchase_at timestamptz;
  refund_at timestamptz;
  failure_at timestamptz;
  attempts_state text;
BEGIN
  IF current_database() <> 'video_platform_db' THEN
    RAISE EXCEPTION 'Expected video_platform_db; refusing a different database';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users x JOIN user_roles ur ON ur.user_id=x.user_id
      JOIN roles r ON r.role_id=ur.role_id WHERE x.user_id=owner_id AND r.role_name='CREATOR') THEN
    RAISE EXCEPTION 'The configured fixture owner must already exist as CREATOR';
  END IF;
  SELECT role_id INTO STRICT role_user FROM roles WHERE role_name='USER';

  -- A complete existing batch is retained, including subsequent legitimate test changes.
  IF EXISTS (SELECT 1 FROM users WHERE user_id=md5(ns || 'customer:0')::uuid) THEN
    IF (SELECT count(*) FROM users WHERE user_id IN
          (SELECT md5(ns || 'customer:' || n)::uuid FROM generate_series(0,24) n)
          AND email LIKE 'qa.reporting.20261003.%@example.invalid' AND enabled=false) <> 25
      OR (SELECT count(*) FROM course_products WHERE id IN
          (SELECT md5(ns || 'product:' || n)::uuid FROM generate_series(0,31) n)
          AND user_id=owner_id AND name LIKE label || '%') <> 30
      OR (SELECT count(*) FROM download_products WHERE id IN
          (SELECT md5(ns || 'product:' || n)::uuid FROM generate_series(0,31) n)
          AND user_id=owner_id AND name LIKE label || '%') <> 2
      OR (SELECT count(*) FROM commerce_orders WHERE id IN
          (SELECT md5(ns || 'order:' || n)::uuid FROM generate_series(0,28) n)
          AND creator_user_id=owner_id AND idempotency_key LIKE ns || '%') <> 29 THEN
      RAISE EXCEPTION 'Existing fixture batch is incomplete or differs; no repair or overwrite performed';
    END IF;
    RAISE NOTICE 'Reporting fixture batch already exists; nothing inserted or reset';
    RETURN;
  END IF;

  -- Plain INSERTs intentionally fail and roll back on any UUID/email/key collision.
  FOR i IN 0..24 LOOP
    u := md5(ns || 'customer:' || i)::uuid;
    INSERT INTO users(user_id,email,password,enabled,created_at,first_name,last_name,
                      auth_provider,onboardingcompleted,city,country)
      VALUES(u,'qa.reporting.20261003.' || lpad(i::text,2,'0') || '@example.invalid',
             '!DISABLED-QA-FIXTURE-NO-LOGIN!',false,anchor-interval '150 days',
             'QA Reporting',CASE WHEN i=0 THEN 'Main Buyer' ELSE 'Customer ' || lpad(i::text,2,'0') END,
             'LOCAL',true,'Fixture City','Fixture Country');
    INSERT INTO user_roles(user_id,role_id) VALUES(u,role_user);
  END LOOP;

  FOR i IN 0..31 LOOP
    p := md5(ns || 'product:' || i)::uuid;
    product_kind := CASE WHEN i IN (2,4) THEN 'DOWNLOAD' ELSE 'COURSE' END;
    title := label || ' ' || CASE i
      WHEN 0 THEN 'Free Course' WHEN 1 THEN 'Paid Course' WHEN 2 THEN 'Paid Download'
      WHEN 3 THEN 'Refund Course' WHEN 4 THEN 'Refund Download' WHEN 5 THEN 'Failed Course'
      WHEN 6 THEN 'Pending Course' WHEN 7 THEN 'Expired Course'
      WHEN 8 THEN 'Manual Access Course' WHEN 9 THEN 'Revoked Free Course'
      ELSE 'Activity Course ' || lpad((i-10)::text,2,'0') END;
    amount := CASE i WHEN 1 THEN 1225 WHEN 2 THEN 400 WHEN 3 THEN 950 WHEN 4 THEN 300
                     WHEN 5 THEN 1150 WHEN 6 THEN 599 WHEN 7 THEN 299 ELSE 0 END;
    IF product_kind='DOWNLOAD' THEN
      INSERT INTO download_products(id,name,description,type,status,user_id,price,customers,
                                    created_at,updated_at,pricing_model,currency)
        VALUES(p,title,'Synthetic reporting fixture; no downloadable file is attached.',
               product_kind,'HIDDEN',owner_id,amount/100.0,0,
               anchor-interval '150 days',anchor,'ONE_TIME','EUR');
    ELSE
      INSERT INTO course_products(id,name,description,type,status,user_id,price,customers,
                                  created_at,updated_at,pricing_model,currency)
        VALUES(p,title,'Synthetic reporting fixture retained for development QA.',
               product_kind,'HIDDEN',owner_id,amount/100.0,0,
               anchor-interval '150 days',anchor,'ONE_TIME','EUR');
      INSERT INTO course_sections(id,title,position,course_product_id,created_at,updated_at)
        VALUES(md5(ns || 'section:' || i)::uuid,'QA fixture section',0,p,
               anchor-interval '150 days',anchor);
      INSERT INTO course_lessons(id,title,type,content,position,section_id,created_at,updated_at)
        VALUES(md5(ns || 'lesson:' || i)::uuid,'QA fixture article','ARTICLE',
               '<p>Synthetic article used for development testing.</p>',0,
               md5(ns || 'section:' || i)::uuid,anchor-interval '150 days',anchor);
    END IF;
  END LOOP;

  FOR i IN 0..28 LOOP
    o := md5(ns || 'order:' || i)::uuid;
    u := md5(ns || 'customer:' || CASE WHEN i<5 THEN 0 ELSE i-4 END)::uuid;
    state := CASE i WHEN 0 THEN 'PAID' WHEN 1 THEN 'REFUNDED' WHEN 2 THEN 'FAILED'
                    WHEN 3 THEN 'PENDING' WHEN 4 THEN 'EXPIRED' ELSE 'PAID' END;
    amount := CASE i WHEN 0 THEN 1625 WHEN 1 THEN 1250 WHEN 2 THEN 1150
                     WHEN 3 THEN 599 WHEN 4 THEN 299 ELSE (i-4)*100 END;
    placed := anchor - CASE i WHEN 0 THEN interval '1 hour' WHEN 1 THEN interval '2 hours'
      WHEN 2 THEN interval '40 minutes' WHEN 3 THEN interval '10 minutes'
      WHEN 4 THEN interval '1 day' ELSE make_interval(days=>1+(i-5)*5) END;
    expiry := placed + interval '30 minutes';
    purchase_at := CASE WHEN state IN ('PAID','REFUNDED') THEN placed+interval '5 minutes' END;
    refund_at := CASE WHEN state='REFUNDED' THEN placed+interval '10 minutes' END;
    failure_at := CASE WHEN state='FAILED' THEN placed+interval '5 minutes' END;
    event_at := coalesce(refund_at,failure_at,purchase_at,placed);
    attempts_state := CASE state WHEN 'PAID' THEN 'SUCCEEDED' ELSE state END;
    INSERT INTO commerce_orders(id,buyer_user_id,creator_user_id,status,currency,
      subtotal_minor,total_minor,idempotency_key,checkout_fingerprint,expires_at,
      paid_at,failed_at,refunded_at,created_at,updated_at)
      VALUES(o,u,owner_id,state,'EUR',amount,amount,ns || 'order:' || i,
             md5(ns || 'order:' || i) || md5(ns || 'fingerprint:' || i),expiry,
             purchase_at,failure_at,refund_at,placed,event_at);
    INSERT INTO commerce_payment_attempts(id,order_id,provider,status,provider_session_id,
      provider_payment_id,amount_minor,currency,failure_code,failure_message,created_at,updated_at)
      VALUES(md5(ns || 'attempt:' || i)::uuid,o,'FAKE',attempts_state,ns || 'session:' || i,
             CASE WHEN state IN ('PAID','REFUNDED') THEN ns || 'payment:' || i END,
             amount,'EUR',CASE WHEN state='FAILED' THEN 'QA_SEEDED_FAILURE' END,
             CASE WHEN state='FAILED' THEN 'Synthetic failure; no provider request.' END,placed,event_at);
    IF state IN ('PAID','REFUNDED','FAILED') THEN
      INSERT INTO commerce_payment_events(id,provider,provider_event_id,order_id,event_type,processed_at)
        VALUES(md5(ns || 'event:' || i || ':initial')::uuid,'FAKE',ns || 'event:' || i || ':initial',o,
               CASE WHEN state='FAILED' THEN 'FAILED' ELSE 'PAID' END,coalesce(purchase_at,failure_at));
    END IF;
    IF state='REFUNDED' THEN
      INSERT INTO commerce_payment_events(id,provider,provider_event_id,order_id,event_type,processed_at)
        VALUES(md5(ns || 'event:' || i || ':refund')::uuid,'FAKE',ns || 'event:' || i || ':refund',o,
               'REFUNDED',refund_at);
    END IF;
  END LOOP;

  -- Main buyer: multi-item paid/refunded orders and single-item failed/pending/expired orders.
  FOR i IN 1..7 LOOP
    p := md5(ns || 'product:' || i)::uuid;
    o := md5(ns || 'order:' || CASE WHEN i<=2 THEN 0 WHEN i<=4 THEN 1 ELSE i-3 END)::uuid;
    item := md5(ns || 'main-item:' || i)::uuid;
    amount := CASE i WHEN 1 THEN 1225 WHEN 2 THEN 400 WHEN 3 THEN 950 WHEN 4 THEN 300
                     WHEN 5 THEN 1150 WHEN 6 THEN 599 ELSE 299 END;
    product_kind := CASE WHEN i IN (2,4) THEN 'DOWNLOAD' ELSE 'COURSE' END;
    SELECT name INTO title FROM (
      SELECT id,name FROM course_products UNION ALL SELECT id,name FROM download_products
    ) products WHERE id=p;
    INSERT INTO commerce_order_items(id,order_id,product_id,product_type,product_name,
                                    unit_amount_minor,quantity,line_total_minor)
      VALUES(item,o,p,product_kind,title || ' (purchase snapshot)',amount,1,amount);
    IF i<=4 THEN
      INSERT INTO product_entitlements(id,user_id,product_id,product_type,status,source,
                                       created_at,revoked_at,purchase_order_item_id)
        SELECT md5(ns || 'main-purchase:' || i)::uuid,buyer_user_id,p,product_kind,
               CASE WHEN i<=2 THEN 'ACTIVE' ELSE 'REVOKED' END,'PURCHASE',paid_at,refunded_at,item
          FROM commerce_orders WHERE id=o;
    END IF;
  END LOOP;

  FOR i IN 1..24 LOOP
    u := md5(ns || 'customer:' || i)::uuid;
    o := md5(ns || 'order:' || (i+4))::uuid;
    item := md5(ns || 'extra-item:' || i)::uuid;
    p := md5(ns || 'product:1')::uuid;
    INSERT INTO commerce_order_items(id,order_id,product_id,product_type,product_name,
                                    unit_amount_minor,quantity,line_total_minor)
      VALUES(item,o,p,'COURSE',label || ' Paid Course (historic snapshot ' || i || ')',i*100,1,i*100);
    INSERT INTO product_entitlements(id,user_id,product_id,product_type,status,source,
                                     created_at,purchase_order_item_id)
      SELECT md5(ns || 'extra-purchase:' || i)::uuid,u,p,'COURSE','ACTIVE','PURCHASE',paid_at,item
        FROM commerce_orders WHERE id=o;
  END LOOP;

  FOR i IN 0..24 LOOP
    INSERT INTO product_entitlements(id,user_id,product_id,product_type,status,source,created_at)
      VALUES(md5(ns || 'free:' || i)::uuid,md5(ns || 'customer:' || i)::uuid,
             md5(ns || 'product:0')::uuid,'COURSE','ACTIVE','FREE_ENROLLMENT',
             anchor-interval '2 days'-make_interval(mins=>i));
  END LOOP;
  FOR i IN 8..31 LOOP
    INSERT INTO product_entitlements(id,user_id,product_id,product_type,status,source,created_at,revoked_at)
      VALUES(md5(ns || 'activity-grant:' || i)::uuid,md5(ns || 'customer:0')::uuid,
             md5(ns || 'product:' || i)::uuid,'COURSE',CASE WHEN i=9 THEN 'REVOKED' ELSE 'ACTIVE' END,
             CASE WHEN i=9 OR i%2=1 THEN 'FREE_ENROLLMENT' ELSE 'ADMIN_GRANT' END,
             anchor-CASE i WHEN 8 THEN interval '1 day' WHEN 9 THEN interval '3 days'
               ELSE make_interval(secs=>10000+(i-10)*100) END,
             CASE WHEN i=9 THEN anchor-interval '3 days'+interval '1 hour' END);
  END LOOP;
  RAISE NOTICE 'Inserted 25 disabled customers, 32 hidden products, 29 orders, 31 items, 77 entitlements';
END
$seed$;

-- Scoped postconditions. A failure rolls back the entire first insertion.
DO $verify$
DECLARE ns constant text := 'vpqa:2026-10-03:reporting-v1:';
BEGIN
  IF (SELECT count(*) FROM commerce_order_items WHERE order_id IN
       (SELECT md5(ns || 'order:' || n)::uuid FROM generate_series(0,28) n)) <> 31
    OR (SELECT count(*) FROM product_entitlements WHERE user_id IN
       (SELECT md5(ns || 'customer:' || n)::uuid FROM generate_series(0,24) n)) <> 77
    OR EXISTS (SELECT 1 FROM commerce_orders o LEFT JOIN commerce_order_items x ON x.order_id=o.id
       WHERE o.id IN (SELECT md5(ns || 'order:' || n)::uuid FROM generate_series(0,28) n)
       GROUP BY o.id,o.total_minor HAVING sum(x.line_total_minor) IS DISTINCT FROM o.total_minor) THEN
    RAISE EXCEPTION 'Reporting fixture postconditions failed';
  END IF;
END
$verify$;
COMMIT;

SELECT 'QA reporting main buyer' AS fixture,md5('vpqa:2026-10-03:reporting-v1:customer:0')::uuid AS customer_id;
SELECT status,count(*) AS seeded_orders,sum(total_minor) AS seeded_total_minor
FROM commerce_orders
WHERE id IN (SELECT md5('vpqa:2026-10-03:reporting-v1:order:' || n)::uuid FROM generate_series(0,28) n)
GROUP BY status ORDER BY status;
