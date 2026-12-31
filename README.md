# mod-mini-biplane（小さな複葉機）

[Immersive Aircraft](https://modrinth.com/mod/immersive-aircraft) の複葉機を、長さ約 1 ブロックに縮めた乗り物を足す mod です。乗ると操縦者も小さくなり、降りると元に戻ります。

雲の高さを現実の約 1,000m に見立てると、複葉機はこの大きさと速さになります。速く飛びすぎないので、マップが急に広がりません。

- 水平飛行は秒速約 5.4 ブロック（ダッシュとほぼ同じ）。1,000 ブロックに約 3 分
- 操作と燃料は元の複葉機と同じ
- 強化部品を付けても最高速は上がらない。武器とロケット花火の加速は付かない
- 元の大きさに戻れない狭い場所では降りられない。そこで機体が壊れたときは、広い場所に出るまで小さいまま
- 作り方: 横一列に 機体・エンジン・プロペラ

NeoForge 1.21.1 と Immersive Aircraft 1.8.0 以降が必要です。**サーバーとクライアントの両方**に入れてください。

## 大きさや速さを変えるとき
`tools/gen_data.py` の値を変えて `mini_biplane.json` を作り直し、`MiniBiplaneMod.SCALE` と `MiniBiplaneEntity.SPEED_RATIO` も合わせます。

## ライセンス
GPL-3.0。機体データは Immersive Aircraft（GPL-3.0）のものを加工しています。モデルと絵は同 mod のものを参照しています。

## ビルド
`./gradlew build` で `build/libs/minibiplane-*.jar` ができます。
