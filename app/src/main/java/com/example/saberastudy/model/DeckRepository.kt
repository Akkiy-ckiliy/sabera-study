package com.example.saberastudy.model

object DeckRepository {

    fun getPresetDecks(): List<StudyDeck> = listOf(
        StudyDeck(
            id = "sabera_demo",
            title = "SABERA・XR 豆知識",
            description = "体験会デモ向け（8問）",
            cards = listOf(
                FlashCard(
                    "sd1",
                    "SABERA の重さは約何g？",
                    "約 38g（普段使い軽量設計）",
                    listOf("38", "38g", "38グラム", "三十八", "さんじゅうはち"),
                ),
                FlashCard(
                    "sd2",
                    "SABERA のディスプレイ配置は？",
                    "右目単眼（640×480）",
                    listOf("右目", "右目単眼", "みぎめ", "単眼", "たんがん", "右"),
                ),
                FlashCard(
                    "sd3",
                    "自由配置キャンバスの解像度は？",
                    "576 × 360 ピクセル",
                    listOf("576", "360", "576かける360", "576×360", "576x360"),
                ),
                FlashCard(
                    "sd4",
                    "SABERA に搭載のセンサは？",
                    "6DoF IMU・タッチ・マイク×2",
                    listOf("imu", "6dof", "タッチ", "マイク", "ジャイロ", "加速度"),
                ),
                FlashCard(
                    "sd5",
                    "めがねの聖地・開発拠点の市は？",
                    "福井県 鯖江市",
                    listOf("鯖江", "鯖江市", "さばえ", "さばえし", "福井"),
                ),
                FlashCard(
                    "sd6",
                    "SABERA で採用の無線規格は？",
                    "BLE 5.3",
                    listOf("ble", "bluetooth", "ブルートゥース", "5.3", "ble5.3"),
                ),
                FlashCard(
                    "sd7",
                    "うなずき判定に使う IMU 軸は？",
                    "Pitch（縦の傾き）",
                    listOf("pitch", "ピッチ", "ぴっち", "縦"),
                ),
                FlashCard(
                    "sd8",
                    "首振り判定に使う IMU 軸は？",
                    "Yaw（横の回転）",
                    listOf("yaw", "ヨー", "よー", "横"),
                ),
            ),
        ),
        StudyDeck(
            id = "english_basic",
            title = "英単語（大学・TOEIC）",
            description = "スキマ時間暗記の定番（10問）",
            cards = listOf(
                FlashCard("en1", "ephemeral", "はかない、短命の", listOf("はかない", "儚い", "短命", "たんめい", "一時的")),
                FlashCard("en2", "ubiquitous", "至る所にある、遍在する", listOf("至る所", "いたるところ", "遍在", "へんざい", "どこにでも")),
                FlashCard("en3", "resilient", "回復力のある、しなやかな", listOf("回復力", "かいふくりょく", "しなやか", "弾力", "立ち直る")),
                FlashCard("en4", "pragmatic", "実用的な、現実主義の", listOf("実用的", "じつようてき", "現実的", "現実主義", "プラグマティック")),
                FlashCard("en5", "ambiguous", "あいまいな、多義的な", listOf("あいまい", "曖昧", "多義的", "はっきりしない")),
                FlashCard("en6", "lucrative", "利益の大きい、もうかる", listOf("利益", "もうかる", "儲かる", "稼げる", "有利")),
                FlashCard("en7", "meticulous", "細心の、几帳面な", listOf("細心", "さいしん", "几帳面", "きちょうめん", "細かい", "丁寧")),
                FlashCard("en8", "tentative", "仮の、暫定的な", listOf("仮", "かり", "暫定", "ざんてい", "試験的")),
                FlashCard("en9", "alleviate", "和らげる、軽減する", listOf("和らげる", "やわらげる", "軽減", "けいげん", "緩和", "楽にする")),
                FlashCard("en10", "consensus", "合意、総意", listOf("合意", "ごうい", "総意", "そうい", "一致", "コンセンサス")),
            ),
        ),
        StudyDeck(
            id = "jp_history",
            title = "日本史 一問一答",
            description = "年号・歴史用語（10問）",
            cards = listOf(
                FlashCard("jh1", "645年 中大兄皇子らの改革は？", "大化の改新", listOf("大化の改新", "たいかのかいしん", "大化改新")),
                FlashCard("jh2", "794年 桓武天皇が遷都した都は？", "平安京", listOf("平安京", "へいあんきょう", "京都")),
                FlashCard("jh3", "1192年 鎌倉幕府を開いた人物は？", "源頼朝", listOf("源頼朝", "みなもとのよりとも", "よりとも", "頼朝")),
                FlashCard("jh4", "1543年 種子島に伝来したものは？", "鉄砲", listOf("鉄砲", "てっぽう", "銃", "火縄銃")),
                FlashCard("jh5", "1600年 天下分け目の戦いは？", "関ヶ原の戦い", listOf("関ヶ原", "関ケ原", "せきがはら", "関ヶ原の戦い")),
                FlashCard("jh6", "1853年 浦賀に来航した人物は？", "ペリー", listOf("ペリー", "ぺりー", "perry")),
                FlashCard("jh7", "1867年 幕府が政権を返上した出来事", "大政奉還", listOf("大政奉還", "たいせいほうかん")),
                FlashCard("jh8", "1889年 発布された日本初の憲法は？", "大日本帝国憲法", listOf("大日本帝国憲法", "明治憲法", "帝国憲法", "だいにっぽんていこくけんぽう")),
                FlashCard("jh9", "1925年 普通選挙法と同時制定の法は？", "治安維持法", listOf("治安維持法", "ちあんいじほう")),
                FlashCard("jh10", "1951年 日本が独立回復した条約は？", "サンフランシスコ平和条約", listOf("サンフランシスコ", "平和条約", "サンフランシスコ講和条約")),
            ),
        ),
        StudyDeck(
            id = "it_terms",
            title = "IT・CS 基礎用語",
            description = "基本情報・開発用語（10問）",
            cards = listOf(
                FlashCard("it1", "BLE は何の略？", "Bluetooth Low Energy", listOf("bluetooth low energy", "ブルートゥースローエナジー", "ローエナジー")),
                FlashCard("it2", "IMU は何の略？", "慣性計測装置 (Inertial Measurement Unit)", listOf("慣性計測装置", "かんせいけいそくそうち", "慣性", "inertial")),
                FlashCard("it3", "HTTP ステータス 404 の意味は？", "Not Found（資源なし）", listOf("not found", "ノットファウンド", "見つからない", "ページがない", "なし")),
                FlashCard("it4", "DB の ACID の A は何？", "Atomicity（原子性）", listOf("atomicity", "原子性", "げんしせい", "アトミシティ")),
                FlashCard("it5", "O(log n) の代表的な探索法は？", "二分探索（Binary Search）", listOf("二分探索", "にぶんたんさく", "バイナリサーチ", "binary search")),
                FlashCard("it6", "MVVM の VM は何の略？", "ViewModel", listOf("viewmodel", "ビューモデル", "びゅーもでる")),
                FlashCard("it7", "公開鍵暗号の代表アルゴリズムは？", "RSA / 楕円曲線暗号", listOf("rsa", "楕円曲線", "だえんきょくせん", "アールエスエー")),
                FlashCard("it8", "Docker コンテナの設計図ファイルは？", "Dockerfile", listOf("dockerfile", "ドッカーファイル", "どっかーふぁいる")),
                FlashCard("it9", "DNS の主な役割は？", "ドメイン名と IP アドレスの変換", listOf("名前解決", "なまえかいけつ", "ipアドレス", "ドメイン", "変換")),
                FlashCard("it10", "Git で変更を履歴に記録するコマンド", "git commit", listOf("git commit", "commit", "コミット", "ギットコミット")),
            ),
        ),
    )
}
