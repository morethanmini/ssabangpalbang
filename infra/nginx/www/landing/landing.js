(function () {
  document.getElementById('record').addEventListener('submit', function (e) { e.preventDefault(); });
  var boxes = Array.prototype.slice.call(document.querySelectorAll('#record input[type=checkbox]'));
  var count = document.getElementById('count'), fill = document.getElementById('fill');
  function render() {
    var on = 0;
    boxes.forEach(function (b) {
      var row = document.querySelector('.report-row[data-for="' + b.id + '"]');
      row.querySelector('.report-done').hidden = !b.checked;
      row.querySelector('.report-wait').hidden = b.checked;
      row.classList.toggle('is-done', b.checked);
      if (b.checked) on++;
    });
    count.textContent = boxes.length + '개 중 ' + on + '개 확인';
    fill.style.transform = 'scaleX(' + (on / boxes.length) + ')';
  }
  boxes.forEach(function (b) { b.addEventListener('change', render); });
  render();
})();
