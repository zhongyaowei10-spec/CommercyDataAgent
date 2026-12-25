"""从保留的旧标准派生PG资产，保留样本、分组及参考值；不调用模型、不自动发布。"""
import argparse
import copy
import hashlib
import json
from pathlib import Path
import re
from collections import Counter
from generate import build_dataset, TABLE_ORDER, literal
from admin_import import build_import, digest

ROOT = Path(__file__).resolve().parents[2]
DEST = ROOT / 'evaluation/postgresql-v1'
TABLE_MAP = {name: 'q_' + name for name in TABLE_ORDER if name != 'accounts'}
TABLE_MAP['customer_profiles'] = 'q_customers'


def pg_sql(sql):
    if sql is None:
        return None
    value = sql
    # 旧资产仅这四种布尔聚合，显式转整数保留TRUE/FALSE/NULL语义。
    cursor = 0
    while True:
        start = value.find('SUM(', cursor)
        if start < 0:
            break
        depth, end, quoted = 1, start + 4, False
        while depth:
            char = value[end]
            if char == "'":
                quoted = not quoted
            elif not quoted:
                depth += (char == '(') - (char == ')')
            end += 1
        body = value[start + 4:end - 1]
        if body in ("status='SUCCEEDED'", "status='FAILED'", 'a.n>=2') or body.startswith('EXISTS('):
            replacement = 'SUM(CAST((' + body + ') AS INTEGER))'
            value = value[:start] + replacement + value[end:]
            cursor = start + len(replacement)
        else:
            cursor = end
    value = re.sub(r"DATE\(CONVERT_TZ\(([\w.]+),'\+00:00','\+08:00'\)\)",
                   r"CAST(\1 AT TIME ZONE 'Asia/Shanghai' AS DATE)", value)
    value = re.sub(r'TIMESTAMPDIFF\(SECOND,([\w.]+),([\w.]+)\)', r'EXTRACT(EPOCH FROM (\2-\1))', value)
    value = value.replace("TIMESTAMPADD(HOUR,-48,'2026-12-12 04:00:00')",
                          "(CAST('2026-12-12T04:00:00Z' AS TIMESTAMPTZ)-INTERVAL '48 hours')")
    for table, target in TABLE_MAP.items():
        value = re.sub(r'\b(FROM|JOIN) ' + table + r'\b', lambda m: m[1] + ' ' + target, value)
    if any(term in value for term in ('CONVERT_TZ', 'TIMESTAMPDIFF', 'TIMESTAMPADD', '`')):
        raise ValueError('unsupported source dialect: ' + sql)
    return value


def apply_pg_review(imported):
    for dataset in imported['datasets']:
        for sample in dataset['cases']:
            definition = sample['definition']
            definition['dialect'] = 'POSTGRESQL'
            definition['seedVersion'] = 'golden-pg-v1'
            definition['reviewRequired'].append('PG_MIGRATION_REVIEW')
            for parameter in definition.get('reference', {}).get('parameters', []):
                raw = parameter['value']
                if re.fullmatch(r'\d{4}-\d\d-\d\d[ T]\d\d:\d\d:\d\d(?:\.\d+)?Z?', raw):
                    parameter['type'] = 'INSTANT'
                    parameter['value'] = raw.replace(' ', 'T').rstrip('Z') + 'Z'
    return imported


def generate_assets(destination=None):
    """默认只构造内存契约；CLI显式给出目录才写派生资产。"""
    originals = json.loads((ROOT / 'evaluation/cases.json').read_text('utf-8'))
    old_refs = json.loads((ROOT / 'evaluation/reference-results.json').read_text('utf-8'))
    cases = copy.deepcopy(originals)
    refs = copy.deepcopy(old_refs)
    fixtures = {}
    for key, fixture in refs['fixtures'].items():
        fixture['source_sha256'] = fixture['sha256']
        fixture['dialect'] = 'POSTGRESQL'
        fixture['seedVersion'] = 'golden-pg-v1'
        fixture['schema_version'] = 'PG-S1'
        fixture['sha256'] = digest({**fixture, 'sha256': None})
        fixtures[(fixture['dataset_version'], fixture['fixture_module'])] = fixture
    for case in cases:
        case['source_schema_version'] = case['schema_version']
        case['schema_version'] = 'PG-S1'
        case['dialect'] = 'POSTGRESQL'
        case['reference_sql'] = pg_sql(case.get('reference_sql'))
        for turn in case['turns']:
            if turn.get('reference_sql'):
                turn['reference_sql'] = pg_sql(turn['reference_sql'])
        for index, contract in refs['contracts'][case['case_id']].items():
            sql = case['turns'][int(index)-1].get('reference_sql') or case['reference_sql']
            contract['source_column_types'] = [column['type'] for column in contract['columns']]
            pg_types = {'NEWDECIMAL':'NUMERIC', 'LONGLONG':'BIGINT', 'LONG':'INTEGER', 'VAR_STRING':'VARCHAR', 'DATETIME':'TIMESTAMPTZ'}
            for column in contract['columns']:
                column['type'] = pg_types.get(column['type'], column['type'])
            contract['source_sql_sha256'] = contract['sql_sha256']
            contract['sql_sha256'] = hashlib.sha256(sql.encode()).hexdigest()
            contract['dataset_sha256'] = fixtures[(case['dataset_version'], case['fixture_module'])]['sha256']
    refs['cases_sha256'] = digest(cases)
    refs['dialect'] = 'POSTGRESQL'
    refs['sourceCasesHash'] = digest(originals)
    imported = build_import(cases, refs)
    apply_pg_review(imported)
    if destination is None:
        return cases, refs, imported
    destination = Path(destination)
    destination.mkdir(parents=True, exist_ok=True)
    for name, value in [('cases.json', cases), ('reference-results.json', refs), ('admin-import.json', imported)]:
        (destination / name).write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', 'utf-8')
    (destination / 'manifest.json').write_text(json.dumps(dict(version='commerce-sql-eval-pg-v1', dialect='POSTGRESQL',
        seedVersion='golden-pg-v1', sourceCasesHash=digest(originals), casesHash=digest(cases), cases=len(cases),
        splitCounts=dict(Counter(c['split'] for c in cases)), status='DRAFT_REQUIRES_REVIEW'), ensure_ascii=False, indent=2)+'\n', 'utf-8')
    all_fixtures = list(fixtures.values())
    for module in ('zero-and-tie', 'release'):
        extra = build_dataset('golden-v1', module=module)['manifest']
        extra.update(dialect='POSTGRESQL', seedVersion='golden-pg-v1', schema_version='PG-S1')
        all_fixtures.append(extra)
    for fixture in all_fixtures:
        data = build_dataset(fixture['dataset_version'], module=fixture['fixture_module'])
        lines = ["SET LOCAL search_path=pg_catalog,evaluation_facts;", "SET LOCAL timezone='UTC';"]
        for table in TABLE_ORDER:
            for row in data['tables'][table]:
                values = ['TRUE' if v is True else 'FALSE' if v is False else literal(v) for v in row.values()]
                lines.append(f"INSERT INTO {table} ({','.join(row)}) VALUES ({','.join(values)});")
        lines.append(data['statements'][-1]+';' if data['statements'][-1].startswith('UPDATE analytics_data_coverage')
                     else "UPDATE analytics_data_coverage SET history_complete=TRUE;")
        module_key = fixture['dataset_version'] + '-' + fixture['fixture_module']
        (destination / 'fixtures').mkdir(exist_ok=True)
        (destination / 'fixtures' / (module_key+'.sql')).write_text('\n'.join(lines)+'\n', 'utf-8')
        (destination / 'fixtures' / (module_key+'-prepare.sql')).write_text(baseline_sql(fixture, lines), 'utf-8')
    return cases, refs, imported


def baseline_sql(fixture, lines):
    """只用于新建、已迁移的独立基线库；重复装载显式失败，不覆盖已登记事实。"""
    sql = ['BEGIN;', "SET LOCAL timezone='UTC';"]
    for table in TABLE_ORDER:
        sql.append(f'CREATE TABLE evaluation_facts.{table} (LIKE commerce.{table} INCLUDING DEFAULTS);')
    sql += ['CREATE TABLE evaluation_facts.analytics_data_coverage (LIKE knowledge.analytics_data_coverage INCLUDING DEFAULTS);',
            'INSERT INTO evaluation_facts.analytics_data_coverage SELECT * FROM knowledge.analytics_data_coverage;']
    sql += lines
    sql += ['ALTER TABLE evaluation_facts.accounts RENAME TO seed_accounts;',
            "SET LOCAL search_path=pg_catalog,knowledge,evaluation,commerce;"]
    if fixture['fixture_module'] == 'release':
        for statement in build_dataset('golden-v1', module='release')['statements'][-4:]:
            sql.append(statement.replace("'S1'", "'PG-S1'") + ';')
    for line in (ROOT/'backend/src/main/resources/db/migration/postgresql/V002__query_views.sql').read_text('utf-8').splitlines():
        if line.startswith('CREATE VIEW '):
            sql.append(line.replace('analytics_query.', 'evaluation_query.').replace(' FROM commerce.', ' FROM evaluation_facts.'))
    sql += ['CREATE TABLE evaluation_facts.evaluation_dataset_manifest(singleton_id integer PRIMARY KEY,descriptor jsonb NOT NULL);',
            'INSERT INTO evaluation_facts.evaluation_dataset_manifest VALUES(1,CAST('+literal(json.dumps(fixture, ensure_ascii=False))+' AS jsonb));',
            'GRANT USAGE ON SCHEMA evaluation_facts,evaluation_query TO commerce_app;',
            'GRANT SELECT ON ALL TABLES IN SCHEMA evaluation_facts TO commerce_app;',
            'GRANT SELECT ON ALL TABLES IN SCHEMA evaluation_query TO commerce_app,commerce_eval_query,commerce_reference;',
            'REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON ALL TABLES IN SCHEMA evaluation_facts FROM commerce_facts,commerce_app;',
            "UPDATE knowledge.schema_tables SET physical_schema='evaluation_query' WHERE version='PG-S1';",
            'COMMIT;']
    return '\n'.join(sql)+'\n'


if __name__ == '__main__':
    argparse.ArgumentParser(description=__doc__).parse_args()
    generated = generate_assets()
    print(json.dumps({'cases': len(generated[0]), 'datasets': len(generated[2]['datasets']), 'status': 'DRAFT_REQUIRES_REVIEW'}))
