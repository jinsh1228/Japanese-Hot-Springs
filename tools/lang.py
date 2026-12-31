"""Update the diffuser translations without rewriting unrelated entries."""
import json
from pathlib import Path

folder = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/japanese_hot_springs/lang'
for lang, name, steps in [
    ('ja_jp', 'バイブラ', ['バイブラの穴が上を向くように、湯船の床に埋め込みます。', '運転中は半径2.5ブロックの範囲に細かい泡が渦を巻いて立ち上がり、水面が白く泡立ちます。', '素手でバイブラを右クリックすると、運転と停止を切り替えられます。']),
    ('en_us', 'Bubble Jet', ['Set the bubble jet into the bath floor with its holes facing up.', 'While running, fine bubbles swirl up across a 2.5-block radius, churning the surface into milky foam.', 'Right-click the jet with an empty hand to switch it off or on.'])]:
    file = folder / (lang + '.json')
    data = json.loads(file.read_text())
    data['block.japanese_hot_springs.vibra'] = name
    data['japanese_hot_springs.ponder.vibra.header'] = name
    for i, step in enumerate(steps, 1):
        data[f'japanese_hot_springs.ponder.vibra.text_{i}'] = step
    file.write_text(json.dumps(data, indent=2, ensure_ascii=False) + '\n')
