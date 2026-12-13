DROP TABLE memo_index;
DROP TABLE chunk_index;
CREATE VIRTUAL TABLE memo_index USING FTS4(`body` TEXT NOT NULL, tokenize=unicode61, content=`memories`);
CREATE VIRTUAL TABLE chunk_index USING FTS4(`body` TEXT NOT NULL, tokenize=unicode61, content=`chunks`);
INSERT INTO memo_index(memo_index) VALUES('rebuild');
INSERT INTO chunk_index(chunk_index) VALUES('rebuild');
