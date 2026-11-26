-- Keep administrator-customized success notices intact while updating the old default.
UPDATE content_items
SET content = REPLACE(content, '7个自然日内到服务点领取', '30个自然日内到服务点领取')
WHERE content_type = 'ORDER_SUCCESS'
  AND content LIKE '%7个自然日内到服务点领取%';
