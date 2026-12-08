from pathlib import Path

root = Path(__file__).resolve().parents[1]
for relative in [
    "android/app/src/main/kotlin/com/yueye/reader/core/BookParser.kt",
    "android/app/src/main/kotlin/com/yueye/reader/data/BookStore.kt",
]:
    path = root / relative
    text = path.read_text(encoding="utf-8")
    # Kotlin source written through an escaping layer contains literal double
    # backslashes in regexes/character literals; Kotlin needs single ones.
    text = text.replace("\\\\", "\\")
    path.write_text(text, encoding="utf-8", newline="\n")
    print(relative)
