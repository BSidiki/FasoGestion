-- V7 : en-tetes figes hors brouillon [C31]
\set ON_ERROR_STOP 1
DO $$
BEGIN
-- vente validee
PERFORM test.new_sale('H1','PV1','D1','C1');
PERFORM test.add_sale_line('H1','H1_a','riz_kg',2,650);
PERFORM fn_validate_sale(test.id('H1'),test.id('admin'));
PERFORM test.expect_fail('v7_entetes','vente validee : total modifie refuse',
  $q$UPDATE sales SET subtotal = 1, total_amount = 1 WHERE id = test.id('H1')$q$, 'FG006');
PERFORM test.expect_fail('v7_entetes','vente validee : client modifie refuse (la dette changerait de client)',
  $q$UPDATE sales SET customer_id = NULL WHERE id = test.id('H1')$q$, 'FG006');
PERFORM test.expect_fail('v7_entetes','vente validee : numero modifie refuse',
  $q$UPDATE sales SET sale_number = 'X-1' WHERE id = test.id('H1')$q$, 'FG006');
PERFORM test.expect_fail('v7_entetes','vente validee : depot modifie refuse',
  $q$UPDATE sales SET stock_location_id = test.id('D3') WHERE id = test.id('H1')$q$, 'FG006');
PERFORM test.expect_ok('v7_entetes','vente validee : notes toujours modifiables',
  $q$UPDATE sales SET notes = 'livree' WHERE id = test.id('H1')$q$);
PERFORM test.expect_ok('v7_entetes','vente validee : annulation (statut, auteur, motif) toujours possible',
  $q$SELECT fn_cancel_sale(test.id('H1'),test.id('admin'),'test V7')$q$);
PERFORM test.expect_fail('v7_entetes','vente annulee : total modifie refuse',
  $q$UPDATE sales SET discount_amount = 0, subtotal = 0, total_amount = 0 WHERE id = test.id('H1')$q$, 'FG006');

-- brouillon : tout reste modifiable
PERFORM test.new_sale('H2','PV1','D1','C1');
PERFORM test.add_sale_line('H2','H2_a','riz_kg',1,650);
PERFORM test.expect_ok('v7_entetes','brouillon : client, depot et totaux modifiables',
  $q$UPDATE sales SET customer_id = NULL, stock_location_id = test.id('D3'), subtotal = 650, total_amount = 650
      WHERE id = test.id('H2')$q$);

-- achat recu et bon de reception valide
PERFORM test.receive('HA1','riz_kg',10,500);
PERFORM test.expect_fail('v7_entetes','achat recu : montant modifie refuse',
  $q$UPDATE purchases SET subtotal = 1, total_amount = 1 WHERE id = test.id('HA1')$q$, 'FG006');
PERFORM test.expect_fail('v7_entetes','achat recu : date modifiee refusee',
  $q$UPDATE purchases SET purchase_date = purchase_date - interval '1 day' WHERE id = test.id('HA1')$q$, 'FG006');
PERFORM test.expect_fail('v7_entetes','reception validee : depot modifie refuse',
  $q$UPDATE goods_receipts SET stock_location_id = test.id('D3') WHERE id = test.id('HA1_r')$q$, 'FG006');
PERFORM test.expect_ok('v7_entetes','reception validee : notes modifiables',
  $q$UPDATE goods_receipts SET notes = 'controle qualite ok' WHERE id = test.id('HA1_r')$q$);
END $$;
