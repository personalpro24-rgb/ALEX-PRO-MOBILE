package ru.alexpro.mobile

internal object RussianSpeech {
    private val units = listOf("ноль","один","два","три","четыре","пять","шесть","семь","восемь","девять")
    private val teens = listOf("десять","одиннадцать","двенадцать","тринадцать","четырнадцать","пятнадцать","шестнадцать","семнадцать","восемнадцать","девятнадцать")
    private val tens = listOf("","","двадцать","тридцать","сорок","пятьдесят","шестьдесят","семьдесят","восемьдесят","девяносто")
    private val hundreds = listOf("","сто","двести","триста","четыреста","пятьсот","шестьсот","семьсот","восемьсот","девятьсот")
    private val scales = listOf(listOf("","",""),listOf("тысяча","тысячи","тысяч"),listOf("миллион","миллиона","миллионов"),listOf("миллиард","миллиарда","миллиардов"),listOf("триллион","триллиона","триллионов"),listOf("квадриллион","квадриллиона","квадриллионов"))
    private fun form(n:Int) = if(n%100 in 11..14) 2 else when(n%10){1->0;2,3,4->1;else->2}
    private fun digits(s:String)=s.map{units[it-'0']}.joinToString(" ")
    private fun integer(s:String):String{
        if(s.isEmpty())return ""
        if(s.length>18||(s.length>1&&s.startsWith("0")))return digits(s)
        var n=s.toLongOrNull()?:return digits(s)
        if(n==0L)return units[0]
        val groups=mutableListOf<String>()
        var k=0
        while(n>0){
            val a=(n%1000).toInt()
            if(a>0){
                val words=mutableListOf<String>()
                if(a/100>0)words.add(hundreds[a/100])
                val b=a%100
                if(b in 10..19)words.add(teens[b-10])
                else{
                    if(b/10>0)words.add(tens[b/10])
                    if(b%10>0)words.add(if(k==1&&b%10==1)"одна" else if(k==1&&b%10==2)"две" else units[b%10])
                }
                if(k>0)words.add(scales[k][form(a)])
                groups.add(words.joinToString(" "))
            }
            n/=1000;k++
        }
        return groups.asReversed().joinToString(" ")
    }
    fun normalize(text:String):String {
        val ascii=buildString{for(c in text)append(if(c.isDigit()&&Character.digit(c,10)>=0)('0'.code+Character.digit(c,10)).toChar() else c)}
        return ascii.replace(Regex("""([+−-]?)((?:[0-9]{1,3}(?:[ \u00A0\u202F][0-9]{3})+|[0-9]+)(?:[.,][0-9]+)?)([ \u00A0]*%)?""")){m->
            val sign=when(m.groupValues[1]){"-" ,"−"->"минус ";"+"->"плюс ";else->""}
            val s=m.groupValues[2].replace(Regex("""[ \u00A0\u202F]"""),"")
            val split=s.split('.',',',limit=2)
            val num=integer(split[0])+(if(split.size==2)" запятая "+digits(split[1]) else "")
            val percent=if(m.groupValues[3].isNotEmpty()){
                val value=split[0].takeLast(3).toIntOrNull()?:0
                " "+if(split.size==2)"процента" else listOf("процент","процента","процентов")[form(value)]
            }else ""
            " "+sign+num+percent+" "
        }.replace(Regex("""\s+""")," ").trim()
    }
}
