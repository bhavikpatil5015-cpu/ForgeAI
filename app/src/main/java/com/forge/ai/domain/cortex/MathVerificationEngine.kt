package com.forge.ai.domain.cortex

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs

data class Calculation(val answer: String, val value: BigDecimal, val percent: BigDecimal? = null)

class MathVerificationEngine {
    private val mc = MathContext.DECIMAL128
    private val hundred = BigDecimal("100")
    private val one = BigDecimal.ONE
    private fun BigDecimal.show() = stripTrailingZeros().toPlainString()
    private val units = mapOf("mm" to (0 to ".001"),"cm" to (0 to ".01"),"m" to (0 to "1"),
        "km" to (0 to "1000"),"in" to (0 to ".0254"),"ft" to (0 to ".3048"),
        "g" to (1 to "1"),"kg" to (1 to "1000"),"lb" to (1 to "453.59237"),
        "s" to (2 to "1"),"min" to (2 to "60"),"h" to (2 to "3600"))
    private val number = """(\d{1,18}(?:\.\d{1,12})?)"""
    private fun saleTerms(text:String): List<BigDecimal>? {
        if (Regex("""[-−]\s*\d|(?:tax|gst|extra|additional|compound|cost[ -]price commission|not|without)\b""").containsMatchIn(text)) return null
        val values = Regex("""$number\s*%?""").findAll(text).toList()
        if (values.size!=4) return null
        val cost=values.singleOrNull { '%' !in it.value } ?: return null
        val rates=values.filter { '%' in it.value }
        val names=Regex("""markup|discount|commission""").findAll(text).toList()
        if (names.size!=3 || names.map { it.value }.distinct().size!=3) return null
        val byName=names.zip(rates).associate { (name,rate) ->
            val gap=if(name.range.first<rate.range.first) text.substring(name.range.last+1,rate.range.first)
                else text.substring(rate.range.last+1,name.range.first)
            if(gap.length>40 || gap.any(Char::isDigit) || names.any { it.value in gap }) return null
            name.value to rate.groupValues[1].toBigDecimal()
        }
        return listOf(cost.groupValues[1].toBigDecimal())+listOf("markup","discount","commission").map(byName::getValue)
    }
    fun calculate(raw: String, previous: String? = null): Calculation? {
        if (raw.length > 512) return null
        return try {
            fun clean(input: String) = normalized(input).replace(Regex("""(?<=\d),(?=\d{3}\b)"""),"")
                .replace(Regex("""^(calculate|solve|what is|convert)\s+"""),"").removeSuffix("?").trim()
            fun canonical(input:String) = clean(input)
                .replace(Regex("""(?<=\d),(?=\d\d,\d{3}\b)"""),"")
                .replace(Regex("""\s*(?:percent(?:age)?|प्रतिशत|फीसदी)"""),"%")
                .replace(Regex("""mark[ -]?up|मार्कअप|बढ़ाकर"""),"markup")
                .replace(Regex("""छूट|chhoot|chhut|डिस्काउंट"""),"discount")
                .replace(Regex("""कमीशन|कमिशन|kamishan"""),"commission")
                .replace(Regex("""\b(?:plus|जोड़)\b"""),"+").replace(Regex("""\bminus\b"""),"-")
                .replace(Regex("""\b(?:times|multiplied by)\b"""),"*").replace("divided by","/")
            var s = canonical(raw)
            val follow=Regex("""(?:same conditions?(?: with)?|now|ab|अब|agar|अगर)?[ ,]*(?:discount\s*)?$number\s*%(?:\s*discount)?(?: karo| ho| हो| कर दो)?[.?]?""").matchEntire(s)
            val operands=if (follow!=null && "discount" in s && previous!=null && previous.length<=512)
                saleTerms(canonical(previous))?.toMutableList()?.apply { this[2]=follow.groupValues[1].toBigDecimal() }
                else saleTerms(s)
            operands?.let {
                val (cost,markup,discount,fee) = it
                require(cost.signum()>0 && discount<=hundred && fee<=hundred)
                val symbol = Regex("[₹$€£]").find(if(follow!=null) previous.orEmpty() else raw)?.value ?: "₹"
                val marked = cost * (one + markup.movePointLeft(2))
                val price = marked * (one - discount.movePointLeft(2))
                val commission = price * fee.movePointLeft(2)
                val net = price - commission - cost
                val rate = net.divide(cost,mc).movePointRight(2)
                val check = (hundred+markup)*(hundred-discount)*(hundred-fee).movePointLeft(4)-hundred
                require(check.compareTo(rate)==0 && (net+cost+commission).compareTo(price)==0)
                val label = when(net.signum()) { 1 -> "profit"; -1 -> "loss"; else -> "break-even" }
                fun money(x: BigDecimal) = x.setScale(2,RoundingMode.HALF_UP).toPlainString()
                return Calculation("$symbol${money(net.abs())} $label (${rate.abs().show()}%). Selling price $symbol${money(price)}, commission $symbol${money(commission)}.",net,rate)
            }
            Regex("""(?:annual )?compound interest (?:on )?₹?$number at $number% (?:for )?([a-z]+|[0-9]{1,3}) years?""").matchEntire(s)?.let {
                val (amount,percent,period) = it.destructured
                val years = period.toIntOrNull() ?: listOf("zero","one","two","three","four","five","six","seven","eight","nine","ten").indexOf(period)
                require(years in 1..100)
                val principal = amount.toBigDecimal()
                val rate = percent.toBigDecimal().movePointLeft(2)
                val total = principal * (one + rate).pow(years)
                var accrued = BigDecimal.ZERO
                repeat(years) { accrued += (principal + accrued) * rate }
                require((total-principal).compareTo(accrued)==0 && accrued.signum()>=0 && total.precision()<512)
                val answer = accrued.setScale(2,RoundingMode.HALF_UP).show()
                return Calculation("$answer (annual compounding)", accrued)
            }
            Regex("""simple interest (?:on )?₹?$number at $number% (?:for )?$number years?""").matchEntire(s)?.let {
                val (principal,rate,years) = it.groupValues.drop(1).map(String::toBigDecimal)
                val interest = (principal * rate * years).movePointLeft(2)
                val total = principal * (one + rate.movePointLeft(2) * years)
                require((total - principal).compareTo(interest)==0)
                return Calculation("Interest ${interest.show()}, total ${total.show()}",interest)
            }
            Regex("""cost ₹?$number[, ]+selling price ₹?$number""").matchEntire(s)?.let {
                val (cost,price) = it.groupValues.drop(1).map(String::toBigDecimal)
                require(cost.signum()>0)
                val net = price - cost
                val rate = net.movePointRight(2).divide(cost,mc)
                require(net.signum()==price.compareTo(cost) && rate.signum()==net.signum() && net+cost==price.setScale(net.scale()))
                val label = if(net.signum()<0) "loss" else if(net.signum()>0) "profit" else "break-even"
                return Calculation("${net.abs().show()} $label (${rate.abs().show()}%)",net,rate)
            }
            Regex("""$number ([a-z]+) (?:to|in) ([a-z]+)""").matchEntire(s)?.let {
                val (x,a,b) = it.destructured
                val from = units[a] ?: return null
                val to = units[b] ?: return null
                require(from.first==to.first)
                val value = x.toBigDecimal().multiply(from.second.toBigDecimal()).divide(to.second.toBigDecimal(),mc)
                return checked(value,x.toDouble()*from.second.toDouble()/to.second.toDouble(), " $b")
            }
            Regex("""(?:compare )?(-?[0-9.]+) (?:vs|and) (-?[0-9.]+)""").matchEntire(s)?.let {
                val (a,b) = it.destructured
                val diff = a.toBigDecimal()-b.toBigDecimal()
                require(diff.signum()==a.toBigDecimal().compareTo(b.toBigDecimal()))
                return Calculation("$a ${listOf("<","=",">")[diff.signum()+1]} $b",diff)
            }
            Regex("""$number% (?:off|discount on) ₹?$number""").matchEntire(s)?.let {
                val (p,x) = it.destructured
                require(p.toBigDecimal()<=hundred)
                return checked(x.toBigDecimal()*(one-p.toBigDecimal().movePointLeft(2)),x.toDouble()*(100-p.toDouble())/100)
            }
            Regex("""₹?$number\s*(?:ka|का)\s*$number\s*%""").matchEntire(s)?.let {
                s = it.groupValues[2]+"% of "+it.groupValues[1]
            }
            s=s.replace(Regex("""[₹$€£]\s*(?=\d)"""),"")
            // A bare date, phone number or ambiguous relative percentage is not an expression.
            if (s.matches(Regex("""\d{4}-\d{2}-\d{2}|\d{1,2}/\d{1,2}/\d{4}""")) ||
                Regex("""[+-]\s*[0-9.]+%$""").containsMatchIn(s)) return null
            s = s.replace("% of ","%*").replace('×','*').replace('÷','/').replace('−','-')
            if (!s.any { it in "+-*/%" } || !s.matches(Regex("""[0-9.()+*/% -]+"""))) return null
            val parser = Parser(s)
            val (result, reference) = parser.expression(0)
            require(parser.peek() == null)
            checked(result,reference)
        } catch (_: IllegalArgumentException) { null } catch (_: ArithmeticException) { null }
    }

    private fun checked(value: BigDecimal, reference: Double, suffix: String = ""): Calculation {
        require(reference.isFinite() && value.scale() in -100..120 && value.precision() <= 100)
        require(abs(value.toDouble()-reference) <= 1e-10 * maxOf(1.0,abs(reference)))
        return Calculation(value.show()+suffix,value)
    }

    // Closed grammar. No identifiers, function calls, exponents or script evaluation.
    private inner class Parser(val s: String) {
        var i = 0
        fun peek(): Char? {
            while (s.getOrNull(i)==' ') i++
            return s.getOrNull(i)
        }
        fun expression(depth: Int, min: Int = 0): Pair<BigDecimal,Double> {
            require(depth<32)
            val first = peek()
            var (a,x) = when(first) {
                '(' -> { i++; val v = expression(depth+1); require(peek()==')'); i++; v }
                '-' -> { i++; val v = expression(depth+1,3); -v.first to -v.second }
                else -> {
                    val start = i
                    while(i<s.length && (s[i].isDigit() || s[i]=='.')) i++
                    require(i-start in 1..30)
                    val n = s.substring(start,i)
                    n.toBigDecimal() to n.toDouble()
                }
            }
            if(peek()=='%') { i++; a=a.movePointLeft(2); x/=100 }
            while(true) {
                val op = peek()
                val rank = when(op) { '+','-' -> 1; '*','/' -> 2; else -> return a to x }
                if(rank<min) return a to x
                i++
                val (b,y) = expression(depth+1,rank+1)
                when(op) {
                    '+' -> { a+=b; x+=y }
                    '-' -> { a-=b; x-=y }
                    '*' -> { a*=b; x*=y }
                    '/' -> { a=a.divide(b,mc); x/=y }
                }
                require(a.precision()<=100 && a.scale() in -100..120)
            }
        }
    }
}
