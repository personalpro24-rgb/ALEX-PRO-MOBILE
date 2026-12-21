package ru.alexpro.mobile

internal object AnswerFormatting{
    private val dangling=Regex("""(?m)(?:^|\n)\s*(?:\d+[.)]|[-*•])\s*(?:[*_#`~]+\s*)?$""")
    fun finish(raw:String):String{
        var s=raw.trim()
        do{val old=s;s=s.replace(dangling,"").trimEnd()}while(s!=old)
        s=s.trimEnd()
        // Identical adjacent lines are an accidental repetition, not a second answer.
        val lines=mutableListOf<String>()
        for(line in s.lines())if(line.isBlank()||lines.lastOrNull()?.trim()!=line.trim())lines.add(line)
        return lines.joinToString("\n").trim()
    }
    fun plain(raw:String,trim:Boolean=true):String=raw
        .replace(Regex("""(?m)^\s*#{1,6}\s+"""),"")
        .replace("**","").replace("__","").replace("```","").replace("`","")
        .replace(Regex("""(?m)^\s*[-*]\s+"""),"• ")
        .let{if(trim)it.trim() else it}
    data class Block(val kind:String,val lines:List<String>)
    fun cells(line:String)=line.trim().trim('|').split('|').map{it.trim()}
    fun blocks(raw:String):List<Block>{
        val lines=raw.lines(); val out=mutableListOf<Block>(); var i=0
        fun separator(s:String)=cells(s).all{it.matches(Regex(":?-{3,}:?"))}
        while(i<lines.size){
            val line=lines[i]; val t=line.trim()
            when{
                t.startsWith("```") -> {i++;val code=mutableListOf<String>();while(i<lines.size&&!lines[i].trim().startsWith("```")){code.add(lines[i++])};if(i<lines.size)i++;out.add(Block("code",code))}
                t.startsWith("|")&&i+1<lines.size&&lines[i+1].trim().startsWith("|")&&separator(lines[i+1]) -> {val rows=mutableListOf(line);i+=2;while(i<lines.size&&lines[i].trim().startsWith("|")){rows.add(lines[i++])};out.add(Block("table",rows))}
                t.matches(Regex("-{3,}|_{3,}|\\*{3,}")) -> {out.add(Block("rule",listOf(line)));i++}
                t.matches(Regex("#{1,6} .+")) -> {out.add(Block("heading",listOf(t)));i++}
                else -> {out.add(Block("text",listOf(line)));i++}
            }
        };return out
    }
}
