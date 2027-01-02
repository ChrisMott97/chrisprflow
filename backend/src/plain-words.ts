// Ordinary words that often start a sentence in a chat. Very short writes them with a small first letter there.
// A word that is not here keeps its capital, because it may be a name, and a capital too many does no harm.
// Endings such as -s, -ed, -ing and -ly are worked out below. Never add a word that is also a name: see EITHER.

const PLAIN = new Set(
  `a about above absolute accident actual add after afternoon again agree ah all allow almost alone along already alright also
although always am amazing an and annoy another answer any anybody anymore anyone anything anyway anyways anywhere apart
apparent appreciate are around arrive as ask asleep assume at ate attach avoid aw awake away awesome awful aww baby back bad
bag bake bar basic be bear beat beautiful became because become bed bedtime been beer before began begin behind being believe
below besides best bet better between beyond bike binned birthday bit bloody boiling book booked boring borrow both bought
bread break breakfast brill brilliant bring broke broken brother brought btw build built bus busy but buy buzzing by bye cab
cake call came can cancel car care carry catch caught change cheap cheaper cheat check cheeky cheer cheers children chill
chilling choose chose chucked class clean clear clever close clothes coffee cold collect come complete confirm confuse
congrats congratulations consider continue cook cool correct cost could count couple course cousin crazy cross cry current cut
cute cuz dance dark darling date day dead deal dear decide deep definite defo delicious deliver depend did die different
difficult dinner dirty do doctor dodgy does dog done door double down draw dream dress drink drive drop dropped drove drunk
dry dude due dunno during each earlier early easier easy eat eight either eleven else email empty end enjoy enough entire
especial etc even evening eventual ever every everybody everyone everything everywhere exact exam excellent except excite
excuse exhaust expect expensive explain extra extreme eye fab face fact fair fall family fancy far fast favourite feel fell
felt few fewer fifteen fifty fight figure fill film final find fine finish fire first fit five fix flat flew flight floor fly
follow food foot football for forgave forget forgot forgotten forward found four free freezing fresh fridge friend from front
full fuming fun funny further future game garden gave general genuine get gimme girl give glad go god goes going gone gonna
goodbye goodnight got gotta grab grand grandma great grew group grow guess gutted guys gym had hair half hand hang happen
happy hard hardly has hate have haven having he head headache health hear heard heat heavy held hell hello help her here hers
hey hi hide high him his hit hm hmm hold holiday home homework honest hopeful horrible hospital hot hour house how however hug
huge hungover hungry hurry hurt husband idea idk if ignore ill imagine immediate important impossible in include incredible
indeed innit inside instead interest into invite is issue it its jealous job join joke journey juice jump just keep kept key
kick kid kids kind kinda kitchen knackered knew know lad laptop last late later latest laugh laundry lazy leave lecture left
legend lemme less lesson let life lift light like likewise line link listen literal little live loads lock lol long longer
look loose lose loss lost lot lots loud love lovely low luck lucky lunch mad made mail main make man many match mate mates
maths matter may maybe me mean meant meanwhile meat meet meeting mention mess message met midnight might milk mind mine minute
miss missed mix moment money month mood more morning most mostly mother move movie much music must my myself nah name nap
naughty near nearly need neither nervous never new news next nice night nightmare nine no nobody none noon nope nor normal not
note nothing notice now nowhere number obvious odd of off offer office often oh ok okay old omg on once one ones online only
oops open or orange order other otherwise ouch our ours out outside over own pack package paid paint pancake parcel parent
park part party pass passport past pay peace people perfect perhaps person phew phone photo pick picture piece pint pissed
pizza place plan plane play please plenty plus point police poor possible post potential practice prefer prepare present
pretty previous price print probable problem promise proper proud prove pub pull push put question quick quiet quite rain ran
rather reach read ready real realise realize reason receive recent reckon recommend red regardless relax remember remind rent
reply rest return ride right ring road room round rubbish rude ruin run rush sad safe said same sandwich sat save saw say
scared school science seat second see seem seen self sell send sent separate serious set seven several shall shame share
shattered she shirt shit shoes shop short should shout show shower shut sick side sign silly similar simple since sing sister
sit six sleep sleepy slept slow small smell smile snack snooze snow so sofa some somebody somehow someone something sometime
sometimes somewhere soon sooner sorry sort sound soup soz space speak special spend spent spoke stand start starving station
stay steal still stole stood stop story straight strange street stress strong stuck study stuff stupid such sudden suggest
summer sun super supper supply suppose sure surprise swear sweet swim switch table take taken talk tall taste taught taxi tbf
tbh tea teach teacher tell ten terrible test text than thank thanks that the their theirs them then there therefore these they
thing think third thirty this those though thought three threw through throw thx ticket tidy tie tight til till time tiny tire
tired to today toilet told tomorrow tonight tonne too took top total touch toward towards town traffic train travel tree trip
trouble trousers true trust truth try tube turn twelve twenty twice two type typical ugh ultimate umbrella unbelievable uncle
under understand understood unfortunate uni unless unlike unlucky until up update upset upstairs us use usual vacuum very
video visit voice wait wake walk wallet wanna want warm was wash waste watch water way we wear weather wedding week weekend
weigh weird welcome well went were wet what whatever wheel when whenever where wherever whether which while who whoever whole
whoops whose why wicked wife wild win wind wine winter wish with within without woke woman won wonder wonderful wont word wore
work world worry worse worst worth would wow write wrong wrote yawn yay yea yeah year years yep yes yesterday yet yo you young
your yours yourself yup zero`.split(/\s+/),
);

/** A name or an ordinary word. In "Will you" and "Mark the date" it is ordinary, in "Will said" it is a name. */
const EITHER = new Set("will may mark hope reading bath bill grace jack rob sue pat drew dawn joy rose chase".split(" "));
const AFTER_ORDINARY = new Set(
  "a all an at be do get have her him his i in it just my not on our that the their them there these they this to up us we you your".split(" "),
);

/** "New York", "Good Friday", "Black Friday": with a capital after them, these are part of the name. */
const NAME_START = new Set("big black boxing east good great green high little long lower new north old red south super upper west white".split(" "));

function isPlain(word: string): boolean {
  if (PLAIN.has(word) || NAME_START.has(word)) return true;
  const stems: string[] = [];
  const cut = (ending: string, ...puts: string[]) => {
    if (word.endsWith(ending)) for (const put of puts) stems.push(word.slice(0, -ending.length) + put);
  };
  cut("s", "");
  cut("ies", "y");
  cut("ied", "y");
  cut("ed", "", "e");
  cut("ing", "", "e");
  cut("ly", "", "le");
  cut("ily", "y");
  cut("ally", "");
  if (/(?:sh|ch|s|x|o)es$/.test(word)) cut("es", "");
  if (/([b-df-hj-np-tv-z])\1(?:ed|ing)$/.test(word)) stems.push(word.replace(/.(?:ed|ing)$/, ""));
  return stems.some((stem) => stem.length > 2 && PLAIN.has(stem));
}

/** Whether [word], the first of its sentence, is an ordinary word. [next] is the word after it, or "". */
export function isOrdinary(word: string, next: string): boolean {
  if (/n['’]t$/i.test(word)) return true; // "Don't": a name never ends like that.
  const plain = word.toLowerCase().replace(/['’]\w+$/, "");
  if (EITHER.has(plain)) return plain === word.toLowerCase() && AFTER_ORDINARY.has(next.toLowerCase().replace(/['’]\w+$/, ""));
  return isPlain(plain) && !(NAME_START.has(plain) && /^[A-Z](?!['’]|\b)/.test(next));
}
