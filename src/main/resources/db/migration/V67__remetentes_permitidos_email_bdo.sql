-- Recebimento de BDO por e-mail: so os remetentes que a empresa autoriza criam BDO. Lista separada por virgula, com
-- enderecos exatos (bdo@cia.com) ou dominios inteiros (@cia.com). Vazia aceita qualquer remetente, como antes.
ALTER TABLE tenant_email_bdo ADD COLUMN remetentes_permitidos VARCHAR(1000);
