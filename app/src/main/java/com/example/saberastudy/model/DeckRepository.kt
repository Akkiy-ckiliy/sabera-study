package com.example.saberastudy.model

object DeckRepository {

    fun getPresetDecks(): List<StudyDeck> = listOf(
        StudyDeck(
            id = "sabera_demo",
            title = "SABERA・XR 豆知識",
            description = "体験会デモ向け（8問）",
            cards = listOf(
                FlashCard("sd1", "SABERA の重さは約何g？", "約 38g（普段使い軽量設計）"),
                FlashCard("sd2", "SABERA のディスプレイ配置は？", "右目単眼（640×480）"),
                FlashCard("sd3", "自由配置キャンバスの解像度は？", "576 × 360 ピクセル"),
                FlashCard("sd4", "SABERA に搭載のセンサは？", "6DoF IMU・タッチ・マイク×2"),
                FlashCard("sd5", "めがねの聖地・開発拠点の市は？", "福井県 鯖江市"),
                FlashCard("sd6", "SABERA で採用の無線規格は？", "BLE 5.3"),
                FlashCard("sd7", "うなずき判定に使う IMU 軸は？", "Pitch（縦の傾き）"),
                FlashCard("sd8", "首振り判定に使う IMU 軸は？", "Yaw（横の回転）"),
            ),
        ),
        StudyDeck(
            id = "english_basic",
            title = "英単語（大学・TOEIC）",
            description = "スキマ時間暗記の定番（10問）",
            cards = listOf(
                FlashCard("en1", "ephemeral", "はかない、短命の"),
                FlashCard("en2", "ubiquitous", "至る所にある、遍在する"),
                FlashCard("en3", "resilient", "回復力のある、しなやかな"),
                FlashCard("en4", "pragmatic", "実用的な、現実主義の"),
                FlashCard("en5", "ambiguous", "あいまいな、多義的な"),
                FlashCard("en6", "lucrative", "利益の大きい、もうかる"),
                FlashCard("en7", "meticulous", "細心の、几帳面な"),
                FlashCard("en8", "tentative", "仮の、暫定的な"),
                FlashCard("en9", "alleviate", "和らげる、軽減する"),
                FlashCard("en10", "consensus", "合意、総意"),
            ),
        ),
        StudyDeck(
            id = "jp_history",
            title = "日本史 一問一答",
            description = "年号・歴史用語（10問）",
            cards = listOf(
                FlashCard("jh1", "645年 中大兄皇子らの改革は？", "大化の改新"),
                FlashCard("jh2", "794年 桓武天皇が遷都した都は？", "平安京"),
                FlashCard("jh3", "1192年 鎌倉幕府を開いた人物は？", "源頼朝"),
                FlashCard("jh4", "1543年 種子島に伝来したものは？", "鉄砲"),
                FlashCard("jh5", "1600年 天下分け目の戦いは？", "関ヶ原の戦い"),
                FlashCard("jh6", "1853年 浦賀に来航した人物は？", "ペリー"),
                FlashCard("jh7", "1867年 幕府が政権を返上した出来事", "大政奉還"),
                FlashCard("jh8", "1889年 発布された日本初の憲法は？", "大日本帝国憲法"),
                FlashCard("jh9", "1925年 普通選挙法と同時制定の法は？", "治安維持法"),
                FlashCard("jh10", "1951年 日本が独立回復した条約は？", "サンフランシスコ平和条約"),
            ),
        ),
        StudyDeck(
            id = "it_terms",
            title = "IT・CS 基礎用語",
            description = "基本情報・開発用語（10問）",
            cards = listOf(
                FlashCard("it1", "BLE は何の略？", "Bluetooth Low Energy"),
                FlashCard("it2", "IMU は何の略？", "慣性計測装置 (Inertial Measurement Unit)"),
                FlashCard("it3", "HTTP ステータス 404 の意味は？", "Not Found（資源なし）"),
                FlashCard("it4", "DB の ACID の A は何？", "Atomicity（原子性）"),
                FlashCard("it5", "O(log n) の代表的な探索法は？", "二分探索（Binary Search）"),
                FlashCard("it6", "MVVM の VM は何の略？", "ViewModel"),
                FlashCard("it7", "公開鍵暗号の代表アルゴリズムは？", "RSA / 楕円曲線暗号"),
                FlashCard("it8", "Docker コンテナの設計図ファイルは？", "Dockerfile"),
                FlashCard("it9", "DNS の主な役割は？", "ドメイン名と IP アドレスの変換"),
                FlashCard("it10", "Git で変更を履歴に記録するコマンド", "git commit"),
            ),
        ),
    )
}
