-- items of an order
create table order_items (id bigint primary key, order_id bigint not null references orders(id) on delete cascade, sku varchar(40) not null, price numeric(10,2) default 0, unique (order_id,sku));
select id,name from customers where id=7;

select status, count(*) from orders
group by status having count(*)>10;
delete from opt_outs where created_at < now() - interval '2 years' and customer_id in (select id from customers where closed_at is not null);
