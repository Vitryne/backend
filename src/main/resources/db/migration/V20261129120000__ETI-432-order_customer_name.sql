-- Nome do cliente gravado no pedido, como o endereço de entrega: o pedido
-- continua mostrando quem comprou mesmo que o cliente mude o nome depois,
-- e as listas da loja não precisam consultar a tabela client.
ALTER TABLE orders ADD COLUMN customer_name VARCHAR(150);

UPDATE orders o
SET customer_name = c.name
FROM client c
WHERE c.user_id = o.user_id;
