create table if not exists placed_order (
    id     bigint auto_increment primary key,
    symbol varchar(10) not null,
    qty    int         not null
);
