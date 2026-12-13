"""Exercise the generated Room schema directly on host SQLite."""
import json
import sqlite3
import unittest
from pathlib import Path


class SchemaTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.execute('pragma foreign_keys=on')
        schema = json.loads(Path('app/schemas/ai.nexus.LocalDb/2.json').read_text())['database']
        self.assertEqual(2, schema['version'])
        for entity in schema['entities']:
            name = entity['tableName']
            self.db.execute(entity['createSql'].replace('${TABLE_NAME}', name))
            for trigger in entity.get('contentSyncTriggers', []):
                self.db.execute(trigger)

    def test_memory_changes(self):
        sql = self.db.execute
        sql("insert into memories(kind,body) values('fact','Кубики')")
        find = "select rowid from memo_index where memo_index match 'кубик*'"
        self.assertEqual([(1,)], sql(find).fetchall())
        sql("update memories set body='Карта'")
        self.assertEqual([], sql(find).fetchall())
        sql("delete from memories")
        self.assertEqual([], sql("select rowid from memo_index where memo_index match 'Карта'").fetchall())

    def test_rag_and_cascade(self):
        sql = self.db.execute
        sql("insert into documents(name,subject) values('lesson','math')")
        sql("insert into chunks(doc,page,body) values(1,2,'Янтарь17')")
        find = """select page from chunks join chunk_index on chunks.id=chunk_index.rowid
                  join documents on documents.id=chunks.doc
                  where chunk_index match 'янтарь17' and subject='math'"""
        self.assertEqual([(2,)], sql(find).fetchall())
        sql("delete from documents")
        self.assertEqual([], sql("select rowid from chunk_index where chunk_index match 'Янтарь17'").fetchall())

    def test_chat_deletion(self):
        self.db.execute("insert into conversations(title) values('test')")
        self.db.execute("insert into messages(chat,role,body) values(1,'user','hello')")
        self.db.execute("delete from conversations")
        self.assertEqual([], self.db.execute('select * from messages').fetchall())

    def test_upgrade_with_content(self):
        db = sqlite3.connect(':memory:')
        self.addCleanup(db.close)
        old = json.loads(Path('app/schemas/ai.nexus.LocalDb/1.json').read_text())['database']
        for entity in old['entities']:
            db.execute(entity['createSql'].replace('${TABLE_NAME}', entity['tableName']))
        db.execute("insert into memories(kind,body) values('fact','Україна')")
        db.execute("insert into documents(name,subject) values('notes','study')")
        db.execute("insert into chunks(doc,page,body) values(1,3,'Урок')")
        db.executescript(Path('app/src/main/assets/migration_1_2.sql').read_text())
        self.assertEqual([(1,)], db.execute("select rowid from memo_index where memo_index match 'україна'").fetchall())
        self.assertEqual([(1,)], db.execute("select rowid from chunk_index where chunk_index match 'урок'").fetchall())
