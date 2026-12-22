-- Customers who spent the most this quarter
with recent as (select customer_id, sum(total) as spent, count(*) as orders from orders where placed_at >= date '2026-10-01' and status not in ('cancelled','refunded') group by customer_id)
select c.id, c.name, c.email, r.spent, r.orders, case when r.spent>1000 then 'gold' when r.spent > 250 then 'silver' else 'basic' end as tier -- used by the mailer
from recent r join customers c on c.id=r.customer_id
  left join addresses a on a.customer_id = c.id and a.kind = 'billing' and a.valid_to is null
where r.spent > 100 and (c.country = 'DE' or c.country='AT')
and not exists (select 1 from opt_outs o where o.customer_id = c.id)
order by r.spent desc, c.name limit 50;

update orders set status='shipped', shipped_at = now() where id = 5012;

insert into customers (name,email,country) values ('Hana Sato','hana@example.com','JP'),
('Omar Haddad','omar@example.com','AE');
