SET NAMES utf8mb4;
USE doctor_platform;

INSERT IGNORE INTO drug_interaction_rule
  (rule_code, dimension, severity, drug_code_a, drug_code_b, trigger_keyword, max_daily_dose, warning_message, alternative_advice, source_citation, status)
VALUES
  ('RULE-ALLERGY-AMOX-PEN', 'ALLERGY', 'BLOCK', 'DRUG-AMOX-025', NULL, '青霉素', NULL,
   '患者存在青霉素过敏史，严禁开具阿莫西林胶囊（β-内酰胺类青霉素制剂）。',
   '建议改用大环内酯类抗菌药物（如阿奇霉素分散片 DRUG-AZI-025）并结合病原学调整。',
   '《国家基本药物临床应用指南》- 青霉素类过敏禁忌条款', 1),
  ('RULE-ALLERGY-CEFU-CEPH', 'ALLERGY', 'BLOCK', 'DRUG-CEFU-025', NULL, '头孢', NULL,
   '患者存在头孢菌素类药物过敏史，严禁开具头孢呋辛酯片。',
   '建议改用非β-内酰胺类抗菌药物（如阿奇霉素分散片）。',
   '《国家基本药物临床应用指南》- 头孢菌素类说明书禁忌', 1),
  ('RULE-ALLERGY-CEFU-PEN-CROSS', 'ALLERGY', 'WARN', 'DRUG-CEFU-025', NULL, '青霉素', NULL,
   '患者有青霉素过敏史，与头孢呋辛酯片存在交叉过敏风险，需谨慎评估并留痕确认。',
   '如既往曾发生青霉素过敏性休克，应禁用头孢类并更换大环内酯类。',
   '《抗菌药物临床应用指导原则》- 交叉过敏警示', 1),
  ('RULE-DDI-IBU-ASP', 'DDI', 'BLOCK', 'DRUG-IBU-02', 'DRUG-ASP-100', NULL, NULL,
   '布洛芬与阿司匹林联用会拮抗抗血小板作用并显著升高消化道出血风险，禁止联用。',
   '如需退热镇痛且患者正在服用低剂量阿司匹林，建议改用对乙酰氨基酚片（注意肝功）。',
   '《中国国家处方集》- 非甾体抗炎药相互作用', 1),
  ('RULE-DOSAGE-PARA-MAX', 'DOSAGE', 'BLOCK', 'DRUG-PARA-05', NULL, NULL, '4g/日',
   '对乙酰氨基酚每日剂量超限可能导致急性重度肝损伤，成人一日不得超过4g（常规建议≤2g）。',
   '请核减单次剂量或给药频次，并检查复方感冒药中是否含相同成分。',
   '《对乙酰氨基酚片药品说明书》- 肝毒性黑框警告', 1),
  ('RULE-CONTRA-METF-RENAL', 'CONTRAINDICATION', 'BLOCK', 'DRUG-METF-05', NULL, '肾功能不全', NULL,
   '严重肾功能不全患者禁用盐酸二甲双胍片（存在乳酸酸中毒风险）。',
   '请结合最新 eGFR 检验结果调整降糖方案。',
   '《中国2型糖尿病防治指南》- 二甲双胍禁忌证', 1),
  ('RULE-CONTRA-ASP-ULCER', 'CONTRAINDICATION', 'WARN', 'DRUG-ASP-100', NULL, '胃炎', NULL,
   '患者既往存在慢性胃炎/消化道病史，长期使用阿司匹林肠溶片需评估胃黏膜保护策略。',
   '可按需联合质子泵抑制剂（如奥美拉唑肠溶胶囊 DRUG-OMEP-20）。',
   '《抗血小板药物消化道损伤预防专家共识》', 1);
