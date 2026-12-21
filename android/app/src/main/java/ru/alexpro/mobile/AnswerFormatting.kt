package ru.alexpro.mobile

internal object AnswerFormatting{
    private val dangling=Regex("""(?m)(?:^|\n)\s*(?:\d+[.)]|[-*•])\s*(?:[*_#`~]+\s*)?$""")
    fun finish(raw:String):String{
        var s=raw.trim()
        do{val old=s;s=s.replace(dangling,"").trimEnd()}while(s!=old)
        s=s.replace(Regex("""(?:\*\*|__|```|##)\s*$"""),"").trimEnd()
        // Stop on a complete sentence if generation hit its token limit mid-sentence.
        if(s.length>100&&!s.last().let{it in ".!?…»\"')"}){
            val last=Regex("""[.!?…](?=\s)""").findAll(s).lastOrNull()
            if(last!=null&&last.range.last>s.length/2)s=s.take(last.range.last+1).trimEnd()
        }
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
}
