package app.termora.terminal

import java.text.BreakIterator


class TerminalLine {

    private val chars = TCharArrayList()
    private val styles = TTextStyleArrayList()

    private var clusters: MutableMap<Int, String>? = null

    private fun setCluster(index: Int, text: String?) {
        if (text == null) clusters?.remove(index)
        else (clusters ?: HashMap<Int, String>().also { clusters = it })[index] = text
    }

    private fun splitAt(index: Int) {
        if (index in 1 until chars.size() && chars.get(index).isSoftHyphen) {
            chars.set(index - 1, Char.Space)
            chars.set(index, Char.Space)
            setCluster(index - 1, null)
        }
    }

    internal fun cellText(index: Int): String {
        if (index !in 0 until chars.size()) return ""
        val ch = chars.get(index)
        if (ch.isNull || ch.isSoftHyphen) return ""
        return clusters?.get(index) ?: ch.toString()
    }

    internal fun slice(from: Int, to: Int): TerminalLine = TerminalLine().also { line ->
        for (i in from.coerceAtLeast(0) until minOf(to, chars.size())) line.appendCell(this, i)
    }

    internal fun appendCell(source: TerminalLine, index: Int) {
        setCluster(chars.size(), source.clusters?.get(index))
        addChar(source.chars.get(index) to source.styles.getTextStyle(index))
    }

    internal fun wideAt(index: Int) = index + 1 in 0 until chars.size() && chars.get(index + 1).isSoftHyphen

    var wrapped = false

    constructor()
    constructor(chars: List<Pair<Char, TextStyle>>) {
        addChars(chars)
    }

    fun addChar(char: Pair<Char, TextStyle>) {
        chars.add(char.first)
        styles.add(char.second)
    }

    fun addChars(chars: List<Pair<Char, TextStyle>>) {
        for (e in chars) {
            this.chars.add(e.first)
            this.styles.add(e.second)
        }
    }

    fun chars(): List<Pair<Char, TextStyle>> {
        val list = mutableListOf<Pair<Char, TextStyle>>()
        for (i in 0 until this.chars.size()) {
            list.add(Pair(this.chars.get(i), this.styles.getTextStyle(i)))
        }
        return list
    }

    fun getText(): String {
        val sb = StringBuilder()

        if (chars.isEmpty()) {
            return sb.toString()
        }

        for (i in chars.size() - 1 downTo 0) {
            if (chars.get(i).isNull) {
                continue
            }

            for (j in 0..i) {
                val ch = chars.get(j)
                if (ch.isNull) {
                    sb.append(Char.Space)
                } else if (ch.isSoftHyphen) {
                    continue
                } else {
                    sb.append(clusters?.get(j) ?: ch.toString())
                }
            }

            break
        }

        return sb.toString()
    }


    /**
     * 写入字符
     */
    fun write(offset: Int, buffer: CharBuffer) {
        modifyChars(
            offset,
            buffer.size,
            buffer
        )
    }


    /**
     * @param offset 从哪一个元素的哪一个下标开始
     */
    private fun modifyChars(offset: Int, count: Int, buffer: CharBuffer) {
        if (count == 0) return
        splitAt(offset)
        splitAt(offset + count)
        while (chars.size() < offset) addChar(Char.Space to buffer.style)
        for (i in 0 until offset) {
            if (chars.size() > i) {
                if (chars.get(i).isNull) {
                    chars.set(i, Char.Space)
                }
            } else {
                break
            }
        }

        for (i in 0 until count) {
            val index = offset + i
            setCluster(index, buffer.clusters[i])
            if (index >= chars.size()) {
                chars.add(buffer.chars[i])
                styles.add(buffer.style)
            } else {
                chars.set(index, buffer.chars[i])
                styles.set(index, buffer.style)
            }
        }
    }


    fun characters(): MutableList<Triple<String, TextStyle, Int>> {
        val result = mutableListOf<Triple<String, TextStyle, Int>>()
        var i = 0
        while (i < chars.size()) {
            val width = if (wideAt(i)) 2 else 1
            result.add(Triple(cellText(i).ifEmpty { " " }, styles.getTextStyle(i), width))
            i += width
        }
        return result
    }

    /**
     * 删除字符，删除字符之后，后面的元素会向前推进。
     *
     * @see [eraseChars]
     */
    fun deleteChars(offset: Int, count: Int, c: Pair<Char, TextStyle>) {
        if (offset !in 0 until chars.size() || count <= 0) return
        val removed = minOf(count, chars.size() - offset)
        splitAt(offset)
        splitAt(offset + removed)
        clusters = clusters?.filterKeys { it !in offset until offset + removed }
            ?.mapKeys { (i, _) -> if (i < offset) i else i - removed }?.toMutableMap()
        for (i in 0 until removed) {
            chars.remove(offset)
            styles.remove(offset)

            chars.add(c.first)
            styles.add(c.second)
        }
    }

    /**
     * 擦除字符，如果擦除的字符原本有字符那么就用空格代替。如果一旦超出原有的字符的长度，那么只保留样式
     */
    fun eraseChars(offset: Int, count: Int, attr: TextStyle) {

        eraseChars(
            offset,
            count,
            Pair(if (count >= actualCount()) Char.Null else Char.Space, attr)
        )
    }

    /**
     * 擦除字符，如果擦除的字符原本有字符那么就用空格代替。如果一旦超出原有的字符的长度，那么只保留样式
     */
    fun eraseChars(offset: Int, count: Int, c: Pair<Char, TextStyle>) {
        if (count <= 0) return
        splitAt(offset)
        splitAt(offset + count)
        for (i in 0 until count) {
            if (offset + i >= chars.size()) {
                break
            }
            setCluster(offset + i, null)
            chars.set(offset + i, c.first)
            styles.set(offset + i, c.second)
        }
    }

    /**
     * 插入字符
     */
    fun insertChars(offset: Int, cols: Int, buffer: CharBuffer) {
        if (offset !in 0 until cols || buffer.isEmpty()) return
        splitAt(offset)
        splitAt(cols - buffer.size)
        while (chars.size() < offset) addChar(Char.Space to buffer.style)
        clusters = clusters?.mapKeys { (i, _) -> if (i < offset) i else i + buffer.size }
            ?.filterKeys { it < cols }?.toMutableMap()
        for (i in 0 until minOf(buffer.size, cols - offset)) {
            setCluster(offset + i, buffer.clusters[i])
            chars.insert(i + offset, buffer.chars[i])
            styles.insert(i + offset, buffer.style)
            if (chars.size() > cols) {
                chars.remove(chars.size() - 1)
                styles.remove(styles.size() - 1)
            }
        }
    }

    fun actualCount(): Int {
        for (i in chars.size() - 1 downTo 0) {
            if (!chars.get(i).isNull) {
                return i + 1
            }
        }
        return 0
    }

    override fun toString(): String {
        return getText()
    }

}

class CharBuffer : Iterable<Char> {

    internal val clusters = mutableMapOf<Int, String>()

    val size get() = chars.size
    val chars: CharArray
    val style: TextStyle

    constructor(chars: CharArray, style: TextStyle) {
        this.style = style
        this.chars = chars
    }

    constructor(text: String, style: TextStyle) {
        this.style = style

        if (text.all { it in ' '..'~' }) {
            this.chars = text.toCharArray()
            return
        }
        val chars = mutableListOf<Char>()
        val breakIterator = BreakIterator.getCharacterInstance()
        breakIterator.setText(text)
        var start = breakIterator.first()
        var end = breakIterator.next()
        while (end != BreakIterator.DONE) {
            val ch = text.substring(start, end)
            val code = ch.codePointAt(0)
            val wide = mk_wcwidth(ch.first()) == 2 || code in 0x1f000..0x1faff ||
                code in 0x20000..0x3fffd || '\ufe0f' in ch
            if (ch.length > 1) clusters[chars.size] = ch
            chars.add(if (ch.first().isSurrogate()) '\ufffd' else ch.first())
            if (wide) chars.add(Char.SoftHyphen)
            start = end
            end = breakIterator.next()
        }

        this.chars = chars.toCharArray()
    }

    fun chunked(offset: Int, length: Int): CharBuffer {
        return CharBuffer(chars.copyOfRange(offset, offset + length), style).also { result ->
            if (clusters.isNotEmpty()) for (i in 0 until length) {
                clusters[offset + i]?.let { result.clusters[i] = it }
            }
        }
    }

    fun isEmpty(): Boolean {
        return size == 0
    }

    override fun iterator(): Iterator<Char> {
        return chars.iterator()
    }

}
